package rego4k.lsp

import org.eclipse.lsp4j.DidChangeTextDocumentParams
import org.eclipse.lsp4j.DidCloseTextDocumentParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.DidSaveTextDocumentParams
import org.eclipse.lsp4j.services.TextDocumentService

/**
 * The notifications of the server about text documents. The editor sends the full text of a document
 * after each change (`TextDocumentSyncKind.Full`).
 */
internal class RegoTextDocumentService(private val server: RegoLanguageServer) : TextDocumentService {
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
}
