package rego4k.bundles.archives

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
 * The files of a bundle as they are stored: a `.tar.gz` file or a directory. Each file has its path as OPA's loader gives it:
 * - In a `.tar.gz` file, the name of the tar entry, with no change. `opa build` writes names such as `/authz/policy.rego`.
 * - In a directory, `/` and the path in the directory, for example `/authz/policy.rego`.
 *
 * OPA compares the `module` of a `wasm` entry in the manifest with this path, so `policy.wasm` is not `/policy.wasm`.
 * The archive holds all the files, also the files that a `Bundle` ignores, for example `README.md`.
 * Signature verification needs them, because a signature covers all the files.
 */
object BundleArchive {
    /**
     * The files of a `.tar.gz` file, in the order of the archive. A path can occur more than one time,
     * because a tar archive can have two entries with the same path. OPA reads both entries.
     */
    fun read(input: InputStream): List<Pair<String, ByteArray>> = Tar.read(GZIPInputStream(input))

    /** The regular files of a directory. As OPA does, it ignores a symbolic link, also a link to a file or a directory. */
    fun read(dir: Path): List<Pair<String, ByteArray>> = Files.walk(dir).use { paths ->
        paths.filter { it.isRegularFile(NOFOLLOW_LINKS) }.toList().map { "/" + dir.relativize(it).invariantSeparatorsPathString to it.readBytes() }
    }

    /** Writes [files] as a `.tar.gz` file. The same files always give the same bytes. */
    fun write(files: List<Pair<String, ByteArray>>, out: OutputStream) {
        GZIPOutputStream(out).let { gzip ->
            Tar.write(files, gzip)
            gzip.finish()
        }
    }
}
