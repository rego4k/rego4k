package rego4k.lsp.workspaces

import rego4k.Rego
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.readText

/**
 * The Rego files of the workspace, by URI. The compiler needs all the modules of a policy, so the workspace holds
 * the files on the disk and the documents that the editor has open. The text of an open document replaces the text
 * on the disk.
 *
 * The functions take a URI in each of its forms, and the workspace keeps the [normalizedUri]. Thus the workspace has
 * each file one time, also if the editor and `Path.toUri` write its URI in different forms.
 *
 * All the functions are synchronized, because the server can call them from more than one thread.
 */
class Workspace(private val rego: Rego) {
    private val onDisk = HashMap<String, String>()
    private val open = HashMap<String, String>()
    private val parsed = HashMap<String, ParsedFile>()

    /** The last parse of each file that gave a module, by URI. */
    private val lastParsed = HashMap<String, ParsedFile>()
    private var files: List<ParsedFile>? = null

    /** Reads each `.rego` file below [folder]. It does not read the directories whose names start with `.`, for example `.git`. */
    @Synchronized
    fun readFolder(folder: Path) {
        Files.walk(folder).use { paths ->
            paths.filter { path -> path.isRegularFile() && path.extension == "rego" && folder.relativize(path).none { it.name.startsWith(".") } }
                .forEach { path -> onDisk[normalizedUri(path.toUri().toString())] = path.readText() }
        }
        files = null
    }

    /** Reads the file at [uri] again from the disk, or forgets it if it does not exist. A URI that is not a `file:` URI has no file. */
    @Synchronized
    fun readFile(uri: String) {
        val key = normalizedUri(uri)
        val path = URI(key).takeIf { it.scheme == "file" }?.let { Path.of(it) }
        if (path != null && path.isRegularFile()) onDisk[key] = path.readText() else onDisk.remove(key)
        files = null
    }

    /** The editor opened the document at [uri], or changed its text to [text]. */
    @Synchronized
    fun edit(uri: String, text: String) {
        open[normalizedUri(uri)] = text
        files = null
    }

    /**
     * The editor closed the document at [uri]. If the workspace has the file on the disk, the file replaces it. The editor
     * can have saved a new text, so the workspace reads the file again.
     */
    @Synchronized
    fun close(uri: String) {
        val key = normalizedUri(uri)
        open.remove(key)
        if (key in onDisk) readFile(key) else files = null
    }

    /**
     * Each file of the workspace, parsed. The list is the same object until a file changes. A file keeps its parse
     * while its text does not change.
     */
    @Synchronized
    fun files(): List<ParsedFile> = files ?: (onDisk + open).map { (uri, text) ->
        parsed[uri]?.takeIf { it.source.text == text } ?: ParsedFile.parse(SourceFile(uri, text), rego).also {
            parsed[uri] = it
            if (it.module != null) lastParsed[uri] = it
        }
    }.also { list ->
        val uris = list.map { it.source.uri }.toSet()
        parsed.keys.retainAll(uris)
        lastParsed.keys.retainAll(uris)
        files = list
    }

    /**
     * Each file of the workspace, as [files] gives it, but with the last parse that gave a module for a file that does not
     * parse now. A file that never parsed has its parse error. While the editor changes a file, the file often does not parse.
     */
    @Synchronized
    fun lastParsedFiles(): List<ParsedFile> = files().map { lastParsed[it.source.uri] ?: it }

    /** The file at [uri], or null if the workspace does not have it. */
    @Synchronized
    fun file(uri: String): ParsedFile? = files().firstOrNull { it.source.uri == normalizedUri(uri) }
}
