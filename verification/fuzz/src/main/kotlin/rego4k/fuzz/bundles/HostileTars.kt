package rego4k.fuzz.bundles

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

/**
 * Builds tar archives and their gzip, for the bundle-reading target. It builds hostile archives too: a header can claim
 * any size, the paths can have `..`, an absolute start or odd characters, and the archive can end in the middle of a file.
 * The reader of rego4k (`BundleArchive`, `Tar`) must read each one without a crash and without unbounded memory.
 */
object HostileTars {
    private const val BLOCK = 512

    /**
     * One tar entry. [declaredSize] overrides the octal size field of the header, for example a huge size or a size that
     * is not octal. If it is null, the header has the size of [content].
     */
    class Entry(val name: String, val content: ByteArray, val typeFlag: Char = '0', val declaredSize: String? = null, val magic: String = "ustar\u0000")

    /**
     * The bytes of a tar archive of the [entries]. If [endBlocks] is true, it ends with two zero blocks, as a tar does.
     * If [truncateAt] is not negative, it cuts the bytes at that length, for an archive that ends in the middle.
     */
    fun tar(entries: List<Entry>, endBlocks: Boolean = true, truncateAt: Int = -1): ByteArray {
        val out = ByteArrayOutputStream()
        for (e in entries) {
            out.write(header(e))
            out.write(e.content)
            out.write(ByteArray((BLOCK - e.content.size % BLOCK) % BLOCK))
        }
        if (endBlocks) out.write(ByteArray(2 * BLOCK))
        val bytes = out.toByteArray()
        return if (truncateAt in 0 until bytes.size) bytes.copyOf(truncateAt) else bytes
    }

    /** The gzip of [tar]. */
    fun gzip(tar: ByteArray): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(tar) } }.toByteArray()

    private fun header(e: Entry): ByteArray {
        val h = ByteArray(BLOCK)
        val name = e.name.toByteArray()
        name.copyInto(h, 0, 0, minOf(name.size, 100))
        put(h, 100, "0000644\u0000")
        put(h, 108, "0000000\u0000")
        put(h, 116, "0000000\u0000")
        put(h, 124, (e.declaredSize ?: e.content.size.toString(8).padStart(11, '0')).take(11))
        put(h, 136, "00000000000\u0000")
        put(h, 148, "        ")
        h[156] = e.typeFlag.code.toByte()
        put(h, 257, e.magic)
        // The checksum is the sum of the header bytes, with the checksum field as 8 spaces.
        put(h, 148, h.sumOf { it.toInt() and 0xff }.toString(8).padStart(6, '0') + "\u0000 ")
        return h
    }

    private fun put(h: ByteArray, offset: Int, s: String) {
        val bytes = s.toByteArray()
        bytes.copyInto(h, offset, 0, minOf(bytes.size, h.size - offset))
    }
}
