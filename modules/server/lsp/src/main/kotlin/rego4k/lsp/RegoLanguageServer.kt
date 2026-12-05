package rego4k.lsp

import org.eclipse.lsp4j.CompletionOptions
import org.eclipse.lsp4j.DidChangeWatchedFilesRegistrationOptions
import org.eclipse.lsp4j.FileSystemWatcher
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.InitializeResult
import org.eclipse.lsp4j.InitializedParams
import org.eclipse.lsp4j.MessageParams
import org.eclipse.lsp4j.MessageType
import org.eclipse.lsp4j.PublishDiagnosticsParams
import org.eclipse.lsp4j.Registration
import org.eclipse.lsp4j.RegistrationParams
import org.eclipse.lsp4j.RenameOptions
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.ServerInfo
import org.eclipse.lsp4j.TextDocumentSyncKind
import org.eclipse.lsp4j.jsonrpc.messages.Either
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.LanguageClientAware
import org.eclipse.lsp4j.services.LanguageServer
import org.eclipse.lsp4j.services.TextDocumentService
import org.eclipse.lsp4j.services.WorkspaceService
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.lsp.diagnostics.Debouncer
import rego4k.lsp.diagnostics.diagnostics
import rego4k.lsp.indexes.Index
import rego4k.lsp.workspaces.ParsedFile
import rego4k.lsp.workspaces.Workspace
import rego4k.impure.stdlib
import rego4k.provided.stdlib
import rego4k.stdlib.stdlib
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.toKotlinDuration
import rego4k.optins.Rego4kVolatile
import rego4k.re2.Re2Engine

/**
 * A language server for Rego v1 files. It gives the diagnostics of the parser and the compiler, the definitions and the
 * references of names, hovers, the outline of a file, completions, and renames.
 *
 * The server knows the [builtins] of the engine, for the compile and for the hovers. After a change, it waits for the
 * time [debounce] without changes before it compiles the workspace and publishes the diagnostics. [onExit] runs when the
 * client sends `exit`: the `main` function stops the process, and a server in a test does nothing.
 *
 * To use it in a process, connect it to a client with lsp4j:
 * ```kotlin
 * val server = RegoLanguageServer()
 * val launcher = LSPLauncher.createServerLauncher(server, input, output)
 * server.connect(launcher.remoteProxy)
 * launcher.startListening()
 * ```
 */
class RegoLanguageServer(
    val builtins: Builtins = Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib + Builtins.Impure.stdlib,
    debounce: Duration = 200.milliseconds,
    private val onExit: () -> Unit = {},
) : LanguageServer, LanguageClientAware {
    private val rego = Rego(builtins)

    /** Creates a language server from Java with a [java.time.Duration] [debounce] delay and an optional [onExit] callback. */
    @JvmOverloads
    constructor(
        builtins: Builtins,
        debounce: java.time.Duration = java.time.Duration.ofMillis(200),
        onExit: Runnable = Runnable { },
    ) : this(builtins, debounce.toKotlinDuration(), onExit::run)
    @Rego4kVolatile val workspace = Workspace(rego)
    private val debouncer = Debouncer(debounce)
    private lateinit var client: LanguageClient
    private var watchFiles = false
    private var published = emptySet<String>()
    private var indexed: Pair<List<ParsedFile>, Index>? = null
    private val textDocumentService = RegoTextDocumentService(this)
    private val workspaceService = RegoWorkspaceService(this)

    override fun connect(client: LanguageClient) {
        this.client = client
    }

    override fun initialize(params: InitializeParams): CompletableFuture<InitializeResult> {
        params.workspaceFolders.orEmpty().forEach { workspace.readFolder(Path.of(URI(it.uri))) }
        watchFiles = params.capabilities?.workspace?.didChangeWatchedFiles?.dynamicRegistration == true
        val capabilities = ServerCapabilities().apply {
            setTextDocumentSync(TextDocumentSyncKind.Full)
            setDefinitionProvider(true)
            setReferencesProvider(true)
            setHoverProvider(true)
            setDocumentSymbolProvider(true)
            setDocumentFormattingProvider(true)
            completionProvider = CompletionOptions(false, listOf("."))
            setRenameProvider(RenameOptions(true))
        }
        diagnose()
        return CompletableFuture.completedFuture(InitializeResult(capabilities, ServerInfo("rego4k")))
    }

    /** Asks the client to tell the server about changes to the `.rego` files on the disk, if the client can. */
    override fun initialized(params: InitializedParams) {
        if (!watchFiles) return
        val watchers = DidChangeWatchedFilesRegistrationOptions(listOf(FileSystemWatcher(Either.forLeft("**/*.rego"))))
        client.registerCapability(RegistrationParams(listOf(Registration("rego-files", "workspace/didChangeWatchedFiles", watchers))))
    }

    override fun shutdown(): CompletableFuture<Any> {
        debouncer.close()
        return CompletableFuture.completedFuture(null)
    }

    override fun exit() = onExit()

    override fun getTextDocumentService(): TextDocumentService = textDocumentService

    override fun getWorkspaceService(): WorkspaceService = workspaceService

    /** The index of the files of the workspace now. The server makes it again only after a file changes. */
    @Rego4kVolatile fun index(): Index = indexOf(workspace.files())

    /** The index of the last parse of each file that gave a module, for the completions (see `Workspace.lastParsedFiles`). */
    @Rego4kVolatile fun lastParsedIndex(): Index = indexOf(workspace.lastParsedFiles())

    /** The index of [files]. If all the files parse, [index] and [lastParsedIndex] have the same files, so they share the index. */
    @Synchronized
    private fun indexOf(files: List<ParsedFile>): Index {
        // Two lists are equal if they have the same ParsedFile objects in the same order.
        indexed?.let { (indexedFiles, index) -> if (indexedFiles == files) return index }
        return Index(files, builtins).also { indexed = files to it }
    }

    /** Compiles the workspace and publishes the diagnostics of each file, after the changes stop (see [Debouncer]). */
    @Rego4kVolatile fun diagnose() = debouncer.submit {
        try {
            val byUri = diagnostics(workspace.files(), rego)
            // A file that left the workspace gets an empty list, so that the editor removes its diagnostics.
            (published - byUri.keys).forEach { client.publishDiagnostics(PublishDiagnosticsParams(it, emptyList())) }
            byUri.forEach { (uri, list) -> client.publishDiagnostics(PublishDiagnosticsParams(uri, list)) }
            published = byUri.keys
        } catch (e: Exception) {
            client.logMessage(MessageParams(MessageType.Error, "rego4k: the diagnostics failed: $e"))
        }
    }
}
