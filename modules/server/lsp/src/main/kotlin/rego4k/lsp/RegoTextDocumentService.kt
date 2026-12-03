package rego4k.lsp

import org.eclipse.lsp4j.CompletionItem
import org.eclipse.lsp4j.CompletionList
import org.eclipse.lsp4j.CompletionParams
import org.eclipse.lsp4j.DefinitionParams
import org.eclipse.lsp4j.DidChangeTextDocumentParams
import org.eclipse.lsp4j.DidCloseTextDocumentParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.DidSaveTextDocumentParams
import org.eclipse.lsp4j.DocumentFormattingParams
import org.eclipse.lsp4j.DocumentSymbol
import org.eclipse.lsp4j.DocumentSymbolParams
import org.eclipse.lsp4j.Hover
import org.eclipse.lsp4j.HoverParams
import org.eclipse.lsp4j.Location
import org.eclipse.lsp4j.LocationLink
import org.eclipse.lsp4j.PrepareRenameDefaultBehavior
import org.eclipse.lsp4j.PrepareRenameParams
import org.eclipse.lsp4j.PrepareRenameResult
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.ReferenceParams
import org.eclipse.lsp4j.RenameParams
import org.eclipse.lsp4j.SymbolInformation
import org.eclipse.lsp4j.TextEdit
import org.eclipse.lsp4j.WorkspaceEdit
import org.eclipse.lsp4j.jsonrpc.messages.Either
import org.eclipse.lsp4j.jsonrpc.messages.Either3
import org.eclipse.lsp4j.services.TextDocumentService
import rego4k.lsp.formats.formatEdits
import rego4k.lsp.completions.completions
import rego4k.lsp.hovers.hover
import rego4k.lsp.outlines.outline
import rego4k.lsp.renames.rename
import rego4k.lsp.renames.renameRange
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletableFuture.completedFuture
import rego4k.optins.Rego4kVolatile

/**
 * The requests and the notifications of the server about text documents. The editor sends the full text of a document
 * after each change (`TextDocumentSyncKind.Full`).
 */
@Rego4kVolatile class RegoTextDocumentService(private val server: RegoLanguageServer) : TextDocumentService {
    override fun didOpen(params: DidOpenTextDocumentParams) {
        server.workspace.edit(params.textDocument.uri, params.textDocument.text)
        server.diagnose()
    }

    override fun didChange(params: DidChangeTextDocumentParams) {
        server.workspace.edit(params.textDocument.uri, params.contentChanges.last().text)
        server.diagnose()
    }

    override fun didClose(params: DidCloseTextDocumentParams) {
        server.workspace.close(params.textDocument.uri)
        server.diagnose()
    }

    /** The editor sent the text with each change, so a save changes nothing. */
    override fun didSave(params: DidSaveTextDocumentParams) {}

    override fun definition(params: DefinitionParams): CompletableFuture<Either<List<Location>, List<LocationLink>>> {
        val index = server.index()
        val occurrence = index.at(params.textDocument.uri, params.position)
        return completedFuture(Either.forLeft(occurrence?.let { index.definitions(it.target) }.orEmpty()))
    }

    override fun references(params: ReferenceParams): CompletableFuture<List<Location>> {
        val index = server.index()
        val occurrence = index.at(params.textDocument.uri, params.position)
        return completedFuture(occurrence?.let { index.references(it.target, params.context.isIncludeDeclaration) }.orEmpty())
    }

    override fun hover(params: HoverParams): CompletableFuture<Hover?> {
        val index = server.index()
        return completedFuture(index.at(params.textDocument.uri, params.position)?.let { hover(it, index, server.builtins) })
    }

    override fun completion(params: CompletionParams): CompletableFuture<Either<List<CompletionItem>, CompletionList>> {
        val source = server.workspace.file(params.textDocument.uri)?.source
        return completedFuture(Either.forLeft(source?.let { completions(it, params.position, server.lastParsedIndex(), server.builtins) }.orEmpty()))
    }

    override fun prepareRename(params: PrepareRenameParams): CompletableFuture<Either3<Range, PrepareRenameResult, PrepareRenameDefaultBehavior>?> =
        completedFuture(renameRange(server.index(), params.textDocument.uri, params.position)?.let { Either3.forFirst(it) })

    override fun rename(params: RenameParams): CompletableFuture<WorkspaceEdit> =
        completedFuture(rename(server.index(), params.textDocument.uri, params.position, params.newName))

    override fun documentSymbol(params: DocumentSymbolParams): CompletableFuture<List<Either<SymbolInformation, DocumentSymbol>>> =
        completedFuture(outline(server.index().definitionsIn(params.textDocument.uri)).map { Either.forRight(it) })

    /** Formats the whole document as `opa fmt` does. The options of the editor do not change the text of OPA. */
    override fun formatting(params: DocumentFormattingParams): CompletableFuture<List<TextEdit>> =
        completedFuture(server.workspace.file(params.textDocument.uri)?.source?.let(::formatEdits).orEmpty())
}
