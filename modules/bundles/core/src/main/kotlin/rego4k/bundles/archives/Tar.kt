package rego4k.bundles.archives

import java.io.InputStream
import java.io.OutputStream
import rego4k.bundles.errors.BundleException
import rego4k.optins.Rego4kVolatile

/**
 * Reads and writes tar archives in the ustar format. OPA bundles use this format.
 *
 * The reader also reads the long names of the pax (`x`) and GNU (`L`) formats, because Go and GNU tar write them.
 * It reads only regular files. It ignores directories and other entries.
 *
 * The writer always writes the same bytes for the same files: it sorts the files by path,
 * and all entries have the same time (0), owner (0) and mode (0644).
 */
@Rego4kVolatile object Tar {
    private const val BLOCK = 512

    /** The regular files of the archive, with their paths, in the order of the archive. A path can occur more than one time. */
    fun read(input: InputStream): List<Pair<String, ByteArray>> {
        val files = mutableListOf<Pair<String, ByteArray>>()
        var longName: String? = null
        while (true) {
            val header = input.readNBytes(BLOCK)
            if (header.all { it == 0.toByte() }) return files
            if (header.size < BLOCK) throw cutOff()
            val size = octal(header, 124, 12)
            // A header can claim any size. `readNBytes` reserves memory only for the bytes that it reads.
            val content = input.readNBytes(minOf(size, Int.MAX_VALUE.toLong()).toInt())
            if (content.size < size) throw cutOff()
            input.skipNBytes((BLOCK - size % BLOCK) % BLOCK)
            when (header[156].toInt().toChar()) {
                '0', '\u0000' -> {
                    files += (longName ?: name(header)) to content
                    longName = null
                }
                'x' -> longName = paxPath(content) ?: longName
                'L' -> longName = String(content).trimEnd('\u0000')
                else -> longName = null
            }
        }
    }

    /** Writes [files] as a tar archive, in the order of their paths. Files with the same path keep their order. */
    fun write(files: List<Pair<String, ByteArray>>, out: OutputStream) {
        for ((path, content) in files.sortedBy { it.first }) {
            out.write(header(path, content.size))
            out.write(content)
            out.write(ByteArray((BLOCK - content.size % BLOCK) % BLOCK))
        }
        out.write(ByteArray(2 * BLOCK))
    }

    private fun cutOff() = BundleException("the tar archive ends in the middle of a file")

    private fun name(header: ByteArray): String {
        val name = text(header, 0, 100)
        val prefix = if (String(header, 257, 5) == "ustar") text(header, 345, 155) else ""
        return if (prefix.isEmpty()) name else "$prefix/$name"
    }

    /** The `path` record of a pax header. Each record has the form `<length> <key>=<value>\n`. */
    private fun paxPath(content: ByteArray): String? =
        String(content).lineSequence().map { it.substringAfter(' ') }.firstOrNull { it.startsWith("path=") }?.removePrefix("path=")

    private fun header(path: String, size: Int): ByteArray {
        val h = ByteArray(BLOCK)
        val (prefix, name) = split(path)
        put(h, 0, name)
        put(h, 100, "0000644")
        put(h, 108, "0000000")
        put(h, 116, "0000000")
        put(h, 124, size.toString(8).padStart(11, '0'))
        put(h, 136, "00000000000")
        put(h, 148, "        ")
        h[156] = '0'.code.toByte()
        put(h, 257, "ustar")
        put(h, 263, "00")
        put(h, 345, prefix)
        put(h, 148, (h.sumOf { it.toInt() and 0xff }).toString(8).padStart(6, '0'))
        return h
    }

    /** Divides [path] into the ustar prefix (at most 155 bytes) and name (at most 100 bytes), at a `/`. */
    private fun split(path: String): Pair<String, String> {
        if (path.toByteArray().size <= 100) return "" to path
        for (i in path.indices.reversed()) {
            if (path[i] != '/') continue
            val prefix = path.substring(0, i)
            val name = path.substring(i + 1)
            if (prefix.toByteArray().size <= 155 && name.toByteArray().size <= 100) return prefix to name
        }
        throw BundleException("the path is too long for a tar archive: $path")
    }

    private fun put(h: ByteArray, offset: Int, s: String) = s.toByteArray().copyInto(h, offset)

    private fun text(h: ByteArray, offset: Int, length: Int): String {
        val end = (offset until offset + length).firstOrNull { h[it] == 0.toByte() } ?: (offset + length)
        return String(h, offset, end - offset)
    }

    private fun octal(h: ByteArray, offset: Int, length: Int): Long =
        text(h, offset, length).trim().ifEmpty { "0" }.toLongOrNull(8) ?: throw BundleException("the tar archive has an invalid header")
}
