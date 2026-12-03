package rego4k.lsp

import org.eclipse.lsp4j.DidChangeConfigurationParams
import org.eclipse.lsp4j.DidChangeWatchedFilesParams
import org.eclipse.lsp4j.services.WorkspaceService
import rego4k.optins.Rego4kVolatile

/** The notifications of the server about the workspace. */
@Rego4kVolatile class RegoWorkspaceService(private val server: RegoLanguageServer) : WorkspaceService {
    /** The server has no configuration. */
    override fun didChangeConfiguration(params: DidChangeConfigurationParams) {}

    /** A `.rego` file on the disk changed, or the client created or deleted it. The server reads it again. */
    override fun didChangeWatchedFiles(params: DidChangeWatchedFilesParams) {
        params.changes.forEach { server.workspace.readFile(it.uri) }
        server.diagnose()
    }
}
