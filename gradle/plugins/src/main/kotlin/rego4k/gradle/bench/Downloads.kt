package rego4k.gradle.bench

import org.gradle.api.logging.Logger
import java.io.File
import java.net.URI
import java.nio.file.Files
import java.security.MessageDigest

/** The name of the operating system in the names of the release files: `darwin` (macOS) or `linux`. */
internal val os = if (System.getProperty("os.name").lowercase().contains("mac")) "darwin" else "linux"

/** True if the processor is ARM. */
internal val arm = System.getProperty("os.arch").let { it == "aarch64" || it == "arm64" }

private fun sha256(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

/**
 * Downloads [url] to [to], unless [to] exists and its checksum is [sha]. If [sha] is null, the published checksum in
 * `<url>.sha256` gives the expected value.
 */
internal fun download(url: String, to: File, sha: String?, logger: Logger) {
    if (to.exists() && (sha == null || sha256(to) == sha)) return
    logger.lifecycle("downloading $url")
    URI(url).toURL().openStream().use { i -> to.outputStream().use { i.copyTo(it) } }
    val want = sha ?: URI("$url.sha256").toURL().readText().trim().split(Regex("\\s+"))[0]
    check(sha256(to) == want) { "checksum mismatch for $url" }
}

/**
 * Makes the symlink [link] to [target], if [target] is set and exists. Thus the tasks use a tool that is installed in a
 * different location, for example in the devcontainer image, and do not download it.
 */
internal fun link(link: File, target: String?) {
    val t = target?.let { File(it) }?.takeIf { it.exists() } ?: return
    val l = link.toPath()
    if (Files.isSymbolicLink(l) && Files.readSymbolicLink(l) == t.toPath()) return
    // If the target is this file, for example through a link to `.bench-tools`, a new link would replace the tool
    // with a link to itself.
    if (Files.exists(l) && Files.isSameFile(l, t.toPath())) return
    l.toFile().deleteRecursively()
    Files.createSymbolicLink(l, t.toPath())
}
