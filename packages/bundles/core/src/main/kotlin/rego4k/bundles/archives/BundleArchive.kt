package rego4k.bundles.archives

import rego4k.bundles.errors.BundleException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isRegularFile
import kotlin.io.path.readBytes

/**
 * The files of a bundle as they are stored: a `.tar.gz` file or a directory. Each file has its path in the bundle,
 * with no `/` at the start, for example `authz/policy.rego` and `.manifest`.
 * The archive holds all the files, also the files that a `Bundle` ignores, for example `policy.wasm`.
 * Signature verification needs them, because a signature covers all the files.
 */
object BundleArchive {
    /**
     * The files of a `.tar.gz` file. If two entries have the same path, this function throws a [BundleException].
     * OPA reads both entries: it merges two data files, and it rejects two modules or two manifests.
     */
    fun read(input: InputStream): Map<String, ByteArray> {
        val files = linkedMapOf<String, ByteArray>()
        for ((path, content) in Tar.read(GZIPInputStream(input))) {
            if (files.put(normalize(path), content) != null) throw BundleException("the bundle has two files at the path ${normalize(path)}")
        }
        return files
    }

    /** The regular files of a directory. As OPA does, it ignores a symbolic link, also a link to a file or a directory. */
    fun read(dir: Path): Map<String, ByteArray> = Files.walk(dir).use { paths ->
        paths.filter { it.isRegularFile(NOFOLLOW_LINKS) }.toList().associate { dir.relativize(it).invariantSeparatorsPathString to it.readBytes() }
    }

    /** Writes [files] as a `.tar.gz` file. The same files always give the same bytes. */
    fun write(files: Map<String, ByteArray>, out: OutputStream) {
        GZIPOutputStream(out).let { gzip ->
            Tar.write(files, gzip)
            gzip.finish()
        }
    }

    /** Removes `/` and `./` at the start of a path in a tar archive. OPA writes paths such as `/data.json`. */
    private fun normalize(path: String) = path.removePrefix("./").removePrefix("/")
}
