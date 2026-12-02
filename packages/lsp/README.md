# rego4k-lsp

`rego4k-lsp` is a language server for Rego v1 files. It uses the Language Server Protocol (LSP), so each editor that has
an LSP client can use it. It uses the parser and the compiler of rego4k, so its errors are the errors of OPA.

## Features

- **Diagnostics.** The server compiles all the modules of the workspace together, because a change in one file can give
  an error in another file. The diagnostics are the errors of the parser and of the compiler, with OPA's messages and codes.
  - The range of an error is the source text of its term. If the error has no term, the range is the word at its location.
  - If a file does not parse, the diagnostics are only the parse errors. A compile without that file can give errors
    that are not correct, for example for a call of a function in that file.
  - The server waits until the changes stop for 200 ms. Then it compiles one time and publishes the diagnostics of each file.
- **Go to definition and references** for these names:
  - rules: single-value, multi-value (`contains`) and partial rules, `default` rules, functions, and their `else`
    branches. A rule can be in a different module or a different package.
  - refs through `data.`, for example `data.lib.roles.admin`, and through imports. An import alias goes to its package.
  - a path above rules goes to the rules below it, for example `roles` for `roles.reader` and `roles.writer`. A path
    below a rule goes to the rule, for example `data.app.users.alice` for the rule `users`.
  - local vars, in their scope. A var in a comprehension or in `every` is a different var from a var with the same name outside it,
    unless the var outside it occurs first or is declared. A var that has the name of a rule refers to the rule, unless `:=`,
    `some` or the args of a function declare it.
  - the vars of the head of a rule with more bodies, for example `x` in `p contains x if { x := 1 } { x := 2 }`. The var
    of the head is the var of each body, so it goes to `x := 1` and to `x := 2`. A var that is not in the head is a
    different var in each body.
  - the `else` keyword goes to its rule.
- **Hover** on the same names:
  - a builtin: its signature with OPA's names of the args and of the result, its description, and the types. The
    builtins come from the `Builtins` that the server has. The builtins of rego4k have the descriptions of OPA. The
    description is a paragraph after the signature.
  - a rule or a function: its kind, its data path, the first line of each definition, and the `title` and the `description`
    of its `# METADATA` blocks.
  - a package: its data path and the number of its modules.
- **Document symbols** (the outline): the package of the file, with its rules and functions.
  - Each rule statement is one entry. A rule with more bodies (`p if { a } { b }`) is one entry, and its range holds
    all the bodies. Regal groups the rules by name: it gives one entry to `p`, with a child entry for each rule of `p`.
    Thus Regal also does not give a body an entry next to the rules. An entry for each body next to the rules would
    have a range inside the range of the first entry.
- **Completion.** The items depend on the ref before the cursor. The character `.` starts a completion.
  - A name gets the keywords of Rego v1, `data` and `input`, the local vars at the cursor, the rules of the package in
    each module of the package, the imports, and the builtins. The names of OPA's internal builtins start with `internal.`,
    and the server does not give them. A builtin has its signature as its detail, and its description as its
    documentation.
  - A ref through `data.` or through an import gets the rules, the packages and the paths above rules below its path.
    For example, `data.lib.` gives the rules and the packages below `data.lib`, and `r.` gives the rules of `data.lib.roles`
    with `import data.lib.roles as r`. The server also completes `import data.` in this way.
  - The name of a builtin namespace with a dot gets the builtins of the namespace, for example `time.` gives `now_ns`.
  - A ref after a local var, a number, a call or `input` gets no items, because the server does not know the value.
  - The kinds of the items: `Keyword` for a keyword, `Module` for `data`, `input`, a package, an import and a path above
    rules, `Field` for a rule, `Function` for a function and a builtin, and `Variable` for a local var.
  - The detail of a builtin is its signature, with OPA's names of the args, as the hover shows it. The detail of a rule
    is its kind and its data path, for example `multi-value rule data.lib.admins`.
  - The local vars at the cursor are the vars of the rule statement and of each comprehension and `every` that hold
    the cursor. The vars of all the bodies and the `else` branches of a rule are in the scope of the rule statement.
  - While the editor changes a document, the document often does not parse. Thus the server reads the ref before the
    cursor from the text now, and it takes the package, the imports and the local vars from the last parse of the
    document that succeeded. The other files also have their last parse that succeeded.
- **Rename** of rules, local vars and imports. The server gives the edits of each file, and `prepareRename` gives the range of the name.
  - A local var: each occurrence of the var in its scope. The var of the head of a rule with more bodies is the var of
    each body, so the rename changes it in each body.
  - A rule: each occurrence of its data path in the workspace, in each module of the rule and in the paths of the imports.
    For a rule with a ref head, for example `roles.reader`, the rename changes the last name, `reader`. A rename at
    `roles` changes the name `roles` of each rule below `data.lib.roles`. A string key stays a string, for example
    `data.lib["admins"]`. A name of an import with an other name stays, for example `r` with `import data.lib.roles as r`.
  - The name of an import, at its alias or at a var that refers to the import: the alias and the vars that refer to the
    import, in its module only. An import without an alias gets the new name as its alias, for example
    `import data.lib as library`. Thus its path stays, and the package or the rule of the path keeps its name.
    A rename at a key of the path of the import renames the rule of the path.
  - The server does not rename a builtin, `input`, `data`, a keyword or a package. `prepareRename` gives null for these
    names, and `rename` gives an error. The data path of a package can also hold base documents, which the server does not know.
  - The new name must be a var name, and not a keyword, `_`, `data` or `input`. Otherwise the server gives an error.
  - If a file of the workspace does not parse, the server does not rename a rule, because the file can have occurrences of the rule.

- **Formatting** of a whole document (`textDocument/formatting`), with the formatter of `rego4k-formatter`. The text
  is the text of `opa fmt`, byte for byte. The options of the editor, for example the size of a tab, do not change it.
  A document that does not parse, or that is already formatted, gets no edit.

The server reads the `.rego` files of the workspace folders when it starts. If the client can watch files, the server
asks it for the changes to `.rego` files on the disk. The text of an open document replaces the text of the file.

The server normalizes the URI of each file (`normalizedUri`). Thus the workspace has each file one time, also if the client
writes its URI in a different form from Java (`Path.toUri`). For example, `file:/a/b.rego`, `file:///a/%62.rego` and
`file:///a/c/../b.rego` are the URI `file:///a/b.rego`. The answers of the server have the normalized URI.

The editor sends the full text of a document after each change (`TextDocumentSyncKind.Full`). The positions are in
UTF-16 characters, as the LSP requires by default.

## Why it is a separate module

The server depends on [Eclipse lsp4j](https://github.com/eclipse-lsp4j/lsp4j) 1.0.0 (Eclipse Public License 2.0), and on gson
through lsp4j. An application that only evaluates policies does not need them. Thus `rego4k-core` stays without them.

The server uses only the public API of core: `Rego` to parse and compile, the AST with its source locations, and the
builtins with their types. `PackageDependenciesTest` checks this.

## Start the server

The server reads the protocol on its standard input and writes it on its standard output.

```sh
./gradlew :lsp:installDist
packages/lsp/build/install/rego4k-lsp/bin/rego4k-lsp
```

The `main` function gives the server `Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml`, so that the parser can read
`# METADATA` blocks, and the compiler knows all the builtins of OPA.

### Use it from an editor

Configure the editor to start the script above for files with the language id `rego`. For example:

- Neovim (0.11 or later):
  ```lua
  vim.lsp.config('rego4k', {
    cmd = { '/path/to/rego4k-lsp' },
    filetypes = { 'rego' },
    root_markers = { '.git' },
  })
  vim.lsp.enable('rego4k')
  ```
- Helix (`languages.toml`):
  ```toml
  [language-server.rego4k]
  command = "/path/to/rego4k-lsp"

  [[language]]
  name = "rego"
  language-servers = ["rego4k"]
  ```
- VS Code: VS Code needs an extension to start a language server. Use a generic LSP client extension, and give it the
  command `/path/to/rego4k-lsp` for the language `rego`. This repository does not have a VS Code extension.

### Use it in a process

`RegoLanguageServer` is an lsp4j `LanguageServer`. Connect it to a client with lsp4j, for example in a test or in an
editor plugin that runs on the JVM:

```kotlin
val server = RegoLanguageServer(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml)
val launcher = LSPLauncher.createServerLauncher(server, input, output)
server.connect(launcher.remoteProxy)
launcher.startListening()
```

The default builtins are `Builtins.stdlib + Builtins.provided + Builtins.impure`. Without `Builtins.yaml`, a `# METADATA` block is a parse error.

## Structure

The packages are layers, from the bottom up:
- `workspaces`: the files of the workspace (`Workspace`), with their text (`SourceFile`) and their parse (`ParsedFile`).
  `SourceFile` converts the positions of rego4k to the positions of the LSP. `normalizedUri` gives the one form of the
  URI of a file.
- `resolution`: the names of one module. `ModuleNames` finds the definitions of the package and of the rules, and
  `RuleOccurrences` finds each name in a rule and resolves it to a `Target`: a data path, a local var of a `Scope`, or a builtin.
- `indexes`: `Index` holds the names of all the modules, and answers the requests for definitions and references.
- `diagnostics`: the errors of the parser and the compiler as LSP diagnostics, and the `Debouncer`.
- `keywords`: the keywords of Rego v1.
- `hovers` and `outlines`: the hovers and the document symbols. `signature` gives the signature of a builtin.
- `completions`: the completion items at a position. They use the signatures of the hovers.
- `formats`: the edit that formats a document.
- `renames`: the range and the edits of a rename.
- `rego4k.lsp`: the server (`RegoLanguageServer`), its services, and `main`.

## Tests

The tests start the server and an lsp4j client in the same process, connected by pipes (`sessions/LspSession.kt`).
- `DiagnosticsTest`, `NavigationTest`, `HoversTest`, `OutlineTest`, `CompletionsTest`, `FormattingTest` and `RenamesTest`
  examine each feature on small workspaces. `RenamesTest` applies the edits of each rename to the texts, and compares the
  new texts.
- `OpaModulesTest` opens the modules of each case of OPA's conformance suite as a workspace. Each case must have no
  diagnostics, because each module compiles in OPA. The test sends a definition, a references, a hover, a completion and
  a `prepareRename` request at the start of each word, and a rename request if the name can be renamed. It also asks
  for the outline of each module. No request may fail, and each edit of a rename must be in the workspace.
- `FileUrisTest` opens a file of the workspace folder with a different form of its URI. The workspace must have the file one time.
- `LongInputsTest` runs the steps of the requests on a module with chains of 20000 operators, on a stack of 512 KB and
  in a time limit of 5 s. The walk over the names of a rule (`RuleOccurrences`) is deep-recursive, so a deep term does
  not overflow the stack.

## Limits

- The server does not complete the keys of `input` or of a local var. It does not know when the cursor is in a comment or
  in a string, so it also completes there.
- A rename does not examine if the new name is free. If a rule or a var already has the new name, the rename can change
  the meaning of the policy.
- The server does not rename the names of `input` imports, or a key of `input`.
- The server does not resolve the names in `input`, and it does not know the base data documents.
- A file that is not in a workspace folder becomes a part of the workspace when the editor opens it.
