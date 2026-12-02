package rego4k.lsp.sessions

import org.eclipse.lsp4j.ClientCapabilities
import org.eclipse.lsp4j.CompletionItem
import org.eclipse.lsp4j.CompletionParams
import org.eclipse.lsp4j.DefinitionParams
import org.eclipse.lsp4j.Diagnostic
import org.eclipse.lsp4j.DidChangeTextDocumentParams
import org.eclipse.lsp4j.DidCloseTextDocumentParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.DocumentFormattingParams
import org.eclipse.lsp4j.DocumentSymbol
import org.eclipse.lsp4j.FormattingOptions
import org.eclipse.lsp4j.DocumentSymbolParams
import org.eclipse.lsp4j.Hover
import org.eclipse.lsp4j.HoverParams
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.InitializedParams
import org.eclipse.lsp4j.Location
import org.eclipse.lsp4j.MessageActionItem
import org.eclipse.lsp4j.MessageParams
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.PrepareRenameParams
import org.eclipse.lsp4j.PublishDiagnosticsParams
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.ReferenceContext
import org.eclipse.lsp4j.ReferenceParams
import org.eclipse.lsp4j.RenameParams
import org.eclipse.lsp4j.ShowMessageRequestParams
import org.eclipse.lsp4j.TextDocumentContentChangeEvent
import org.eclipse.lsp4j.TextEdit
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextDocumentItem
import org.eclipse.lsp4j.VersionedTextDocumentIdentifier
import org.eclipse.lsp4j.WorkspaceEdit
import org.eclipse.lsp4j.WorkspaceFolder
import org.eclipse.lsp4j.launch.LSPLauncher
import rego4k.builtins.Builtins
import rego4k.lsp.RegoLanguageServer
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.LanguageServer
import java.nio.channels.Channels
import java.nio.channels.Pipe
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * A [RegoLanguageServer] and an lsp4j client in one process, connected by two pipes. The test acts as an editor: it opens
 * and changes documents, waits for the diagnostics, and sends requests. The server reads the `.rego` files in [folder].
 * It has the builtins of `main`, so that it reads the `# METADATA` blocks.
 *
 * After each notification, the session waits for the diagnostics, unless the test asks it not to wait. Then the diagnostics
 * of an earlier notification cannot arrive later. [diagnostics] gives the diagnostics after the last notification.
 */
class LspSession(folder: Path? = null, debounce: Duration = 10.milliseconds) : AutoCloseable {
    private val lock = ReentrantLock()
    private val publishedNow = lock.newCondition()
    private val received = HashMap<String, List<Diagnostic>>()
    private val publications = HashMap<String, Int>()
    private val logs = mutableListOf<String>()
    private val openUris = mutableSetOf<String>()

    private val client = object : LanguageClient {
        override fun publishDiagnostics(diagnostics: PublishDiagnosticsParams) = lock.withLock {
            received[diagnostics.uri] = diagnostics.diagnostics
            publications.merge(diagnostics.uri, 1, Int::plus)
            publishedNow.signalAll()
        }

        override fun logMessage(message: MessageParams) = lock.withLock { logs += message.message }
        override fun telemetryEvent(`object`: Any?) {}
        override fun showMessage(messageParams: MessageParams) {}
        override fun showMessageRequest(requestParams: ShowMessageRequestParams): CompletableFuture<MessageActionItem> = CompletableFuture.completedFuture(null)
    }

    private val toServer = Pipe.open()
    private val toClient = Pipe.open()
    private val server: LanguageServer

    init {
        val languageServer = RegoLanguageServer(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml, debounce)
        val serverLauncher = LSPLauncher.createServerLauncher(languageServer, Channels.newInputStream(toServer.source()), Channels.newOutputStream(toClient.sink()))
        languageServer.connect(serverLauncher.remoteProxy)
        serverLauncher.startListening()
        val clientLauncher = LSPLauncher.createClientLauncher(client, Channels.newInputStream(toClient.source()), Channels.newOutputStream(toServer.sink()))
        clientLauncher.startListening()
        server = clientLauncher.remoteProxy
        val params = InitializeParams().apply {
            capabilities = ClientCapabilities()
            workspaceFolders = listOfNotNull(folder?.let { WorkspaceFolder(it.toUri().toString(), "workspace") })
        }
        server.initialize(params).get(10, TimeUnit.SECONDS)
        server.initialized(InitializedParams())
    }

    /** Opens the document at [uri]. The server publishes its diagnostics for the URI [published] (see `normalizedUri`). */
    fun open(uri: String, text: String, published: String = uri) {
        openUris += published
        notify(await = true) { server.textDocumentService.didOpen(DidOpenTextDocumentParams(TextDocumentItem(uri, "rego", 1, text))) }
    }

    fun change(uri: String, text: String, await: Boolean = true) = notify(await) {
        server.textDocumentService.didChange(DidChangeTextDocumentParams(VersionedTextDocumentIdentifier(uri, 2), listOf(TextDocumentContentChangeEvent(text))))
    }

    fun closeDocument(uri: String) {
        notify(await = true) { server.textDocumentService.didClose(DidCloseTextDocumentParams(TextDocumentIdentifier(uri))) }
        openUris -= uri
    }

    /**
     * Forgets the diagnostics that the client received, and sends a notification that makes the server publish new diagnostics.
     * If [await] is true, waits for the diagnostics of each open document. The server publishes the diagnostics of all the
     * files together, so the diagnostics of this notification cannot arrive after the next notification.
     */
    private fun notify(await: Boolean, send: () -> Unit) {
        lock.withLock { received.clear() }
        send()
        if (await) diagnostics(*openUris.toTypedArray())
    }

    /** The diagnostics of each of the [uris], after the last change. Waits for the server to publish them. */
    fun diagnostics(vararg uris: String): Map<String, List<Diagnostic>> = lock.withLock {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!received.keys.containsAll(uris.toList())) {
            check(publishedNow.awaitNanos(deadline - System.nanoTime()) > 0) { "no diagnostics for ${uris.filter { it !in received }}" }
        }
        uris.associateWith { received.getValue(it) }
    }

    /** The number of `publishDiagnostics` notifications for [uri] since the start. */
    fun publications(uri: String): Int = lock.withLock { publications[uri] ?: 0 }

    /** The messages of the server to the log of the client. A server that works correctly sends none. */
    fun logs(): List<String> = lock.withLock { logs.toList() }

    fun definitions(uri: String, position: Position): List<Location> =
        server.textDocumentService.definition(DefinitionParams(TextDocumentIdentifier(uri), position)).get(10, TimeUnit.SECONDS).left

    fun references(uri: String, position: Position, includeDeclaration: Boolean = true): List<Location> =
        server.textDocumentService.references(ReferenceParams(TextDocumentIdentifier(uri), position, ReferenceContext(includeDeclaration))).get(10, TimeUnit.SECONDS)

    fun hover(uri: String, position: Position): Hover? = server.textDocumentService.hover(HoverParams(TextDocumentIdentifier(uri), position)).get(10, TimeUnit.SECONDS)

    fun outline(uri: String): List<DocumentSymbol> =
        server.textDocumentService.documentSymbol(DocumentSymbolParams(TextDocumentIdentifier(uri))).get(10, TimeUnit.SECONDS).map { it.right }

    fun formatting(uri: String): List<TextEdit> =
        server.textDocumentService.formatting(DocumentFormattingParams(TextDocumentIdentifier(uri), FormattingOptions(4, true))).get(10, TimeUnit.SECONDS)
    fun completion(uri: String, position: Position): List<CompletionItem> =
        server.textDocumentService.completion(CompletionParams(TextDocumentIdentifier(uri), position)).get(10, TimeUnit.SECONDS).left

    fun prepareRename(uri: String, position: Position): Range? =
        server.textDocumentService.prepareRename(PrepareRenameParams(TextDocumentIdentifier(uri), position)).get(10, TimeUnit.SECONDS)?.first

    fun rename(uri: String, position: Position, newName: String): WorkspaceEdit =
        server.textDocumentService.rename(RenameParams(TextDocumentIdentifier(uri), position, newName)).get(10, TimeUnit.SECONDS)

    override fun close() {
        server.shutdown().get(10, TimeUnit.SECONDS)
        server.exit()
        toServer.sink().close()
        toClient.sink().close()
    }
}

/**
 * The position of the [occurrence]-th [snippet] in [text], and then [offset] characters further. For example,
 * `position(text, "allow", 1)` is the start of the second `allow`.
 */
fun position(text: String, snippet: String, occurrence: Int = 0, offset: Int = 0): Position {
    var index = -1
    repeat(occurrence + 1) { index = text.indexOf(snippet, index + 1).also { check(it >= 0) { "no ${occurrence + 1}. \"$snippet\"" } } }
    return positionAt(text, index + offset)
}

/** The position of the character at [offset] in [text]. */
fun positionAt(text: String, offset: Int): Position {
    val line = text.substring(0, offset).count { it == '\n' }
    return Position(line, offset - (text.lastIndexOf('\n', offset - 1) + 1))
}

/** The range of the [occurrence]-th [snippet] in [text]. */
fun range(text: String, snippet: String, occurrence: Int = 0): Range =
    Range(position(text, snippet, occurrence), position(text, snippet, occurrence, snippet.length))
