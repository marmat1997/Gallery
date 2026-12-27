package org.fossify.gallery.helpers

import java.io.RandomAccessFile

/** Plain Kotlin parsing of Motion Photo files, with no Android dependencies. */
object MotionPhotoParser {
    private val ITEM_TAG = Regex("""<[\w-]+:Item\b[^>]*>""")
    private val SEMANTIC = Regex("""Item:Semantic\s*=\s*"MotionPhoto"""")
    private val LENGTH = Regex("""Item:Length\s*=\s*"(\d+)"""")

    /**
     * Length in bytes of the main video, counted from the end of the file, as declared in the XMP
     * container directory. Samsung files also hold a short auto play clip before it.
     */
    fun getVideoLength(xmp: String): Long? {
        val item = ITEM_TAG.findAll(xmp).map { it.value }.firstOrNull { SEMANTIC.containsMatchIn(it) }
        return item?.let { LENGTH.find(it) }?.groupValues?.get(1)?.toLongOrNull()?.takeIf { it > 0 }
    }

    /** End of the last complete MP4 box, so vendor trailers are left out of exported videos. */
    @Suppress("MagicNumber")
    fun getMp4End(file: RandomAccessFile, start: Long, limit: Long): Long {
        var position = start
        val type = ByteArray(4)
        while (position + 8 <= limit) {
            file.seek(position)
            var size = file.readInt().toLong() and 0xFFFFFFFFL
            file.readFully(type)
            val isBoxType = type.all { it.toInt().toChar().isLetterOrDigit() }
            if (size == 1L && position + 16 <= limit) size = file.readLong()
            if (!isBoxType || size < 8 || size > limit - position) break
            position += size
        }
        return position
    }
}
