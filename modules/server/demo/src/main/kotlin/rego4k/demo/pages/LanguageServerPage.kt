package rego4k.demo.pages

import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.code
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.id
import kotlinx.html.li
import kotlinx.html.ol
import kotlinx.html.p
import kotlinx.html.pre
import kotlinx.html.section
import org.http4k.core.Method.GET
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.routing.RoutingHttpHandler
import org.http4k.routing.bind
import java.io.File

/**
 * `GET /lsp`: the page that tells how to set up an editor for the language server of `rego4k-server-lsp`. The editor
 * starts the language server itself, so the page gives the path of the start [script] on this computer. If the demo
 * does not know the path (the [script] is null), the page tells how to get it.
 */
fun languageServerRoute(script: File?): RoutingHttpHandler =
    "/lsp" bind GET to { Response(OK).header("Content-Type", "text/html; charset=utf-8").body(languageServerPage(script)) }

private fun languageServerPage(script: File?): String = document("Language server", "page") {
    val path = script?.path ?: "/path/to/rego4k-lsp"
    h1 { +"Language server" }
    p {
        +"rego4k has a language server for Rego files. It shows OPA's compile errors while you type, goes to definitions "
        +"and references, renames rules, shows the signatures of the builtins, completes names and formats with the "
        +"text of "
        code { +"opa fmt" }
        +". The "
        a(LSP_README) { +"README of rego4k-server-lsp" }
        +" tells about each feature."
    }
    p {
        id = "process"
        +"The editor starts the language server itself, as a process on your computer. The language server reads the "
        +"protocol on its standard input and writes it on its standard output. It does not connect to this demo server."
    }
    h2 { +"Build the start script" }
    pre { +"just lsp" }
    p {
        id = "script"
        when {
            script == null -> { +"It prints the path of the start script. Use that path in place of "; code { +path }; +" below." }
            script.isFile -> { +"The start script on this computer is "; code { +path }; +"." }
            else -> { +"It writes the start script to "; code { +path }; +". The script is not there yet." }
        }
    }
    p {
        +"The script needs Java 21. On Windows, use "
        code { +"rego4k-lsp.bat" }
        +". Each editor below starts the script for the files "
        code { +"*.rego" }
        +"."
    }
    editor("vscode", "VS Code") {
        p {
            +"VS Code starts a language server only from an extension. This extension of two files starts the script. "
            +"Make the directory "
            code { +"~/.vscode/extensions/rego4k-lsp" }
            +", put the two files in it, run "
            code { +"npm install" }
            +" in it, and restart VS Code."
        }
        p { code { +"package.json" } }
        snippet(VSCODE_PACKAGE, path)
        p { code { +"extension.js" } }
        snippet(VSCODE_EXTENSION, path)
        p {
            +"The extension also gives VS Code the language "
            code { +"rego" }
            +". To format on save, set "
            code { +"\"editor.formatOnSave\": true" }
            +" for Rego files."
        }
    }
    editor("neovim", "Neovim") {
        p { +"Neovim 0.11 or later. Put this in your "; code { +"init.lua" }; +"." }
        snippet(NEOVIM, path)
    }
    editor("intellij", "IntelliJ IDEA") {
        ol {
            li { +"Install the plugin LSP4IJ of Red Hat." }
            li { +"Open Settings, then Languages & Frameworks, then Language Servers. Click +." }
            li { +"In the tab Server, set the name "; code { +"rego4k" }; +" and the command "; code { +path }; +"." }
            li { +"In the tab Mappings, add the file name pattern "; code { +"*.rego" }; +" with the language id "; code { +"rego" }; +"." }
        }
    }
    editor("helix", "Helix") {
        p { +"Put this in "; code { +"~/.config/helix/languages.toml" }; +". Helix knows the language "; code { +"rego" }; +"." }
        snippet(HELIX, path)
    }
    editor("emacs", "Emacs") {
        p { +"Emacs 29 or later, with eglot. If you do not have "; code { +"rego-mode" }; +", the first two lines make a mode." }
        snippet(EMACS, path)
    }
}

/** A section with the [id] and the [name] of an editor, and its [setup]. */
private fun FlowContent.editor(id: String, name: String, setup: FlowContent.() -> Unit) {
    section("editor") {
        this.id = id
        h2 { +name }
        setup()
    }
}

/** The [text] of a configuration, with the [path] of the start script in place of `SCRIPT`. */
private fun FlowContent.snippet(text: String, path: String) {
    pre { +text.replace("SCRIPT", path) }
}

private const val LSP_README = "https://github.com/savagematt/rego4k/blob/main/modules/server/lsp/README.md"

private val VSCODE_PACKAGE = """
    {
      "name": "rego4k-lsp",
      "publisher": "local",
      "version": "0.0.1",
      "engines": { "vscode": "^1.82.0" },
      "main": "./extension.js",
      "activationEvents": ["onLanguage:rego"],
      "contributes": {
        "languages": [{ "id": "rego", "aliases": ["Rego"], "extensions": [".rego"] }]
      },
      "dependencies": { "vscode-languageclient": "9.0.1" }
    }
""".trimIndent()

private val VSCODE_EXTENSION = """
    const { LanguageClient } = require('vscode-languageclient/node');

    let client;

    exports.activate = () => {
      client = new LanguageClient('rego4k', 'rego4k', { command: 'SCRIPT' }, {
        documentSelector: [{ scheme: 'file', language: 'rego' }],
      });
      return client.start();
    };

    exports.deactivate = () => client && client.stop();
""".trimIndent()

private val NEOVIM = """
    vim.lsp.config('rego4k', {
      cmd = { 'SCRIPT' },
      filetypes = { 'rego' },
      root_markers = { '.git' },
    })
    vim.lsp.enable('rego4k')
""".trimIndent()

private val HELIX = """
    [language-server.rego4k]
    command = "SCRIPT"

    [[language]]
    name = "rego"
    language-servers = ["rego4k"]
""".trimIndent()

private val EMACS = """
    (define-derived-mode rego-mode prog-mode "Rego")
    (add-to-list 'auto-mode-alist '("\\.rego\\'" . rego-mode))
    (with-eval-after-load 'eglot
      (add-to-list 'eglot-server-programs '(rego-mode . ("SCRIPT"))))
    (add-hook 'rego-mode-hook #'eglot-ensure)
""".trimIndent()
