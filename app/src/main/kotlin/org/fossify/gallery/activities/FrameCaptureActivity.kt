package org.fossify.gallery.activities

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.widget.SeekBar
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import org.fossify.commons.extensions.rescanPaths
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.gallery.R
import org.fossify.gallery.databinding.ActivityFrameCaptureBinding
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.concurrent.Executors

/** Picks one frame of a video, or of the video inside a motion photo, and saves it as a JPG. */
class FrameCaptureActivity : SimpleActivity() {
    companion object {
        const val EXTRA_PATH = "frame_path"
        const val EXTRA_OFFSET = "frame_offset"
        const val EXTRA_LENGTH = "frame_length"
        const val EXTRA_POSITION_MS = "frame_position_ms"

        private const val DEFAULT_STEP_MS = 33
        private const val JPEG_QUALITY = 95
    }

    private val binding by viewBinding(ActivityFrameCaptureBinding::inflate)

    // every retriever call runs on this single thread
    private val worker = Executors.newSingleThreadExecutor()
    private val retriever = MediaMetadataRetriever()
    private var path = ""
    private var stepMs = DEFAULT_STEP_MS

    @Volatile
    private var wantedMs = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            insets
        }

        path = intent.getStringExtra(EXTRA_PATH) ?: return finish()
        wantedMs = savedInstanceState?.getInt(EXTRA_POSITION_MS)
            ?: intent.getLongExtra(EXTRA_POSITION_MS, 0L).toInt()

        binding.framePrevious.setOnClickListener { binding.frameSeekbar.progress -= stepMs }
        binding.frameNext.setOnClickListener { binding.frameSeekbar.progress += stepMs }
        binding.frameSave.setOnClickListener { saveFrame() }
        binding.frameSeekbar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) = showFrame(progress)
            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
        })

        openVideo()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(EXTRA_POSITION_MS, wantedMs)
    }

    override fun onDestroy() {
        super.onDestroy()
        worker.execute { retriever.release() }
        worker.shutdown()
    }

    private fun openVideo() {
        val offset = intent.getLongExtra(EXTRA_OFFSET, 0L)
        val length = intent.getLongExtra(EXTRA_LENGTH, File(path).length())
        worker.execute {
            try {
                FileInputStream(path).use { retriever.setDataSource(it.fd, offset, length) }
                val duration = readNumber(MediaMetadataRetriever.METADATA_KEY_DURATION)
                val frames = readNumber(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)
                if (frames > 0 && duration > 0) {
                    stepMs = (duration / frames).coerceAtLeast(1)
                }

                runOnUiThread {
                    val start = wantedMs.coerceIn(0, duration)
                    binding.frameSeekbar.max = duration
                    binding.frameSeekbar.progress = start
                    showFrame(start)
                }
            } catch (e: Exception) {
                showErrorToast(e)
                finish()
            }
        }
    }

    private fun readNumber(key: Int) = retriever.extractMetadata(key)?.toIntOrNull() ?: 0

    private fun decodeFrame(positionMs: Int): Bitmap? =
        retriever.getFrameAtTime(positionMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)

    private fun showFrame(positionMs: Int) {
        wantedMs = positionMs
        binding.framePosition.text = String.format(Locale.getDefault(), "%.3f s", positionMs / 1000f)
        worker.execute {
            // skip the requests that are already outdated while dragging
            if (positionMs != wantedMs) return@execute
            val frame = decodeFrame(positionMs) ?: return@execute
            runOnUiThread { binding.frameImage.setImageBitmap(frame) }
        }
    }

    private fun saveFrame() {
        val positionMs = wantedMs
        worker.execute {
            try {
                val frame = decodeFrame(positionMs) ?: return@execute toast(R.string.frame_not_saved)
                val source = File(path)
                var target = File(source.parentFile, "${source.nameWithoutExtension}_frame_$positionMs.jpg")
                var index = 1
                while (target.exists()) {
                    target = File(source.parentFile, "${source.nameWithoutExtension}_frame_${positionMs}_${index++}.jpg")
                }

                target.outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
                rescanPaths(arrayListOf(target.absolutePath))
                toast(R.string.frame_saved)
            } catch (e: Exception) {
                showErrorToast(e)
            }
        }
    }
}
