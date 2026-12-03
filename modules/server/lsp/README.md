# rego4k-server-lsp

`rego4k-server-lsp` is a language server for Rego v1 files. Each editor with a client for the Language Server Protocol (LSP) can
use it, for example VS Code, Neovim and Helix. It uses the parser, the compiler and the formatter of rego4k. Thus your
editor shows the errors of OPA, the builtins of OPA and the format of `opa fmt`, but it does not need an `opa` binary.

## What it is for

**You rename a rule that three files use.** The rule `is_admin` is in `authz/roles.rego`. The rule `allow` in
`authz/allow.rego` calls it, and `api/gate.rego` reads it as `data.authz.is_admin`. You put the cursor on `is_admin` and
rename it to `is_operator`. The server changes the name in the three files, and it does not change a local var that has
the same name.

**You get OPA's compile errors while you type.** Your CI runs `opa check`, and it fails on a call with the wrong arguments.
With the server, your editor shows the same error with the same text, about 200 ms after you stop typing. The server
compiles all the files of the workspace together. Thus a change in a library file shows the errors that it causes in the
files that use the library.

**You review a policy that uses other packages.** The policy has `permit if data.authz.allow`. You go to the definition of
`allow`, and the editor opens the two rules `allow` in `authz/allow.rego`. You ask for the references of a rule, and the
editor lists each place that reads it, through `data.` or through an import.

**You do not remember the arguments of a builtin.** You put the mouse on `time.parse_rfc3339_ns`. The editor shows OPA's
signature, `ns := time.parse_rfc3339_ns(value)`, OPA's description and the types. When you type `time.`, the
editor lists the builtins of `time` with their signatures.

**You want `opa fmt` on save, but the machine has no OPA.** The server formats a document with the text of `opa fmt`,
byte for byte. Configure the editor to format on save, and each save gives the format that `opa fmt --fail` in your CI
expects.

## Quick start

The server is a JVM program. It reads the protocol on its standard input and writes it on its standard output.

1. Build the start script:
   ```sh
   ./gradlew :server-lsp:installDist
   ```
2. Configure your editor to start `modules/server/lsp/build/install/rego4k-lsp/bin/rego4k-lsp` for Rego files.
   In the examples below, `/path/to/rego4k-lsp` is the full path of this script.

`just lsp` builds the script and prints its full path. The script needs Java 21. On Windows, use `rego4k-lsp.bat`.

### Neovim (0.11 or later)

```lua
vim.lsp.config('rego4k', {
  cmd = { '/path/to/rego4k-lsp' },
  filetypes = { 'rego' },
  root_markers = { '.git' },
})
vim.lsp.enable('rego4k')

-- Optional: format with opa fmt on save.
vim.api.nvim_create_autocmd('BufWritePre', {
  pattern = '*.rego',
  callback = function() vim.lsp.buf.format() end,
})
```

### Helix (`languages.toml`)

```toml
[language-server.rego4k]
command = "/path/to/rego4k-lsp"

[[language]]
name = "rego"
language-servers = ["rego4k"]
auto-format = true
```

### VS Code

VS Code starts a language server only from an extension. This extension of two files starts the script. Make the
directory `~/.vscode/extensions/rego4k-lsp`, put the two files in it, run `npm install` in it, and restart VS Code.
The extension also gives VS Code the language `rego`. To format on save, set `"editor.formatOnSave": true` for Rego
files.

`package.json`:

```json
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
```

`extension.js`:

```js
const { LanguageClient } = require('vscode-languageclient/node');

let client;

exports.activate = () => {
  client = new LanguageClient('rego4k', 'rego4k', { command: '/path/to/rego4k-lsp' }, {
    documentSelector: [{ scheme: 'file', language: 'rego' }],
  });
  return client.start();
};

exports.deactivate = () => client && client.stop();
```

### IntelliJ IDEA

1. Install the plugin LSP4IJ of Red Hat.
2. Open Settings, then Languages & Frameworks, then Language Servers. Click +.
3. In the tab Server, set the name `rego4k` and the command `/path/to/rego4k-lsp`.
4. In the tab Mappings, add the file name pattern `*.rego` with the language id `rego`.

### Emacs (29 or later, with eglot)

If you do not have `rego-mode`, the first two lines make a mode.

```elisp
(define-derived-mode rego-mode prog-mode "Rego")
(add-to-list 'auto-mode-alist '("\\.rego\\'" . rego-mode))
(with-eval-after-load 'eglot
  (add-to-list 'eglot-server-programs '(rego-mode . ("/path/to/rego4k-lsp"))))
(add-hook 'rego-mode-hook #'eglot-ensure)
```

## A tour of the features

The examples use this workspace of three files.

```rego
# authz/roles.rego
package authz

is_admin if input.user.role == "admin"
```

```rego
# authz/allow.rego
package authz

allow if is_admin

allow if {
	input.method == "GET"
	input.path == ["public"]
}
```

```rego
# api/gate.rego
package api

import data.authz

permit if authz.allow

audit if data.authz.is_admin

stamp := time.parse_rfc3339_ns(input.time)
```

### Diagnostics

Change `permit if authz.allow` to `permit if authz.allow(1)`. The editor marks `authz.allow(1)` with an error that has
the code `rego_type_error` and this message:

```text
undefined function data.authz.allow
```

For the same files, `opa check` gives `gate.rego:5: rego_type_error: undefined function data.authz.allow`. A type error also shows its details. For `n := count(1)`, the
editor shows:

```text
count: invalid argument(s)
	have: (number, ???)
	want: (collection: any<...>, n: number)
```

If a file does not parse, the editor shows only the parse errors, for example `unexpected eof token`. A compile without
that file can give wrong errors in the other files, so the server does not compile until each file parses.

### Go to definition and references

Go to the definition of `allow` in `authz.allow`. The editor goes to the two rules `allow` in `authz/allow.rego`. Go to
the definition of `is_admin` in `data.authz.is_admin`, and the editor goes to `authz/roles.rego`. The references of
`is_admin` are its definition and the two places that use it, in `allow.rego` and in `gate.rego`.

The server also resolves these names:

- an import alias, which goes to its package;
- a path above rules, for example `roles` in `roles.reader`, which goes to each rule below it;
- a local var, which goes to its declaration in its own scope;
- the `else` keyword, which goes to its function or rule.

A local var with the name of a rule hides the rule. Thus `allow := 1` in a body declares a new var, and the definition
of `allow` after it is that var.

### Hover

Put the mouse on `parse_rfc3339_ns` in `gate.rego`. The editor shows:

````text
```rego
ns := time.parse_rfc3339_ns(value)
```

Returns the time in nanoseconds parsed from the string in RFC3339 format. `undefined` if the result would be outside the valid time range that can fit within an `int64`.

- `value`: `string`

Returns `ns`: `number`
````

A rule shows its kind, its data path and the first line of each definition. The hover of `allow` in `authz.allow` is:

````text
rule `data.authz.allow`
```rego
allow if is_admin
allow if {
```
````

If a rule has a `# METADATA` block, the hover also shows its `title` and its `description`. A package shows its path and
its number of modules, for example ``package `data.authz` (2 modules)``.

### Completion

Type `x := authz.` in `gate.rego`. The editor lists the rules of the package:

```text
is_admin   rule data.authz.is_admin
allow      rule data.authz.allow
```

Type `y := time.`, and the editor lists the builtins of `time`, for example `parse_rfc3339_ns` with the detail
`ns := time.parse_rfc3339_ns(value)`. A name without a dot gets the keywords, `data`, `input`, the local vars, the rules of
the package, the imports and the builtins.

While you type, a document often does not parse. Thus the server reads the text before the cursor from the document now.
It takes the package, the imports and the local vars from the last parse of the document that succeeded.

### Rename

Rename `is_admin` to `is_operator` in `roles.rego`. The server gives one edit in each file:

| File | Before | After |
|---|---|---|
| `authz/roles.rego` | `is_admin if input.user.role == "admin"` | `is_operator if input.user.role == "admin"` |
| `authz/allow.rego` | `allow if is_admin` | `allow if is_operator` |
| `api/gate.rego` | `audit if data.authz.is_admin` | `audit if data.authz.is_operator` |

A rename of a local var changes the var only in its scope. A rename of an import alias changes the alias and its uses in
its module. If an import has no alias, the new name becomes its alias. For example, a rename of `authz` gives
`import data.authz as access`, so the package keeps its name.

The server does not rename a builtin, `input`, `data`, a keyword or a package. The new name must be a var name, and it must
not be a keyword, `_`, `data` or `input`.

### Formatting

The editor sends `textDocument/formatting`, for example on save. The server replaces the text with the text of `opa fmt`:

```rego
package api
import data.authz
permit if { authz.allow
  input.user != "bob" }
```

becomes

```rego
package api

import data.authz

permit if {
	authz.allow
	input.user != "bob"
}
```

The tab size of the editor does not change the result. A document that does not parse, or that is already formatted, gets
no edit.

### Outline

The outline of a file is its package, with one entry for each rule statement and each function. The outline of
`authz/allow.rego` is `package authz` with two entries `allow: rule`.

## How it works

When it starts, the server reads the `.rego` files of the workspace folders. If the editor can watch files, the server
also gets the changes on the disk. The text of an open document replaces the text of its file. The editor sends the full
text of a document after each change.

After a change, the server waits until the changes stop for 200 ms. Then it compiles all the modules of the workspace one
time, with the compiler of rego4k, and it publishes the diagnostics of each file. For navigation, hover, completion and
rename, the server resolves each name in a module to a data path, a local var or a builtin. An index of all the modules
then finds the definitions and the uses of each data path.

## Limits

| Topic | Limit |
|---|---|
| Completion | The server does not complete the keys of `input` or of a local var. It also completes in comments and in strings. |
| Rename | The server does not examine if the new name is free. If a rule or a var already has the new name, the meaning of the policy can change. |
| Rename | If a file of the workspace does not parse, the server does not rename a rule. |
| Rename | The server does not rename `input` imports or the keys of `input`. |
| Data | The server does not resolve the names in `input`, and it does not know the base data documents. |
| Workspace | A file outside the workspace folders becomes a part of the workspace when the editor opens it. |

## For developers

### Use the server in a process

`RegoLanguageServer` is an lsp4j `LanguageServer`. Connect it to a client with lsp4j, for example in a test or in an
editor plugin that runs on the JVM:

```kotlin
val server = RegoLanguageServer(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml)
val launcher = LSPLauncher.createServerLauncher(server, input, output)
server.connect(launcher.remoteProxy)
launcher.startListening()
```

The default builtins are `Builtins.stdlib + Builtins.provided + Builtins.impure`. Without `Builtins.yaml`, a `# METADATA`
block is a parse error. The `main` function adds `Builtins.yaml`.

### Why it is a separate module

The server depends on [Eclipse lsp4j](https://github.com/eclipse-lsp4j/lsp4j) 1.0.0 (Eclipse Public License 2.0), and on
gson through lsp4j. An application that only evaluates policies does not need them, so `rego4k-core` stays without them.
The server uses only the public API of core. `PackageDependenciesTest` checks this.

The module is in [`server`](../README.md), because it is a server that a client starts: an editor starts it and talks
to it with the protocol. It is not a `ServerModule` of the decision server, and it does not use http4k. Its start script
keeps the short name `rego4k-lsp`, because an editor configuration names the script.

### Structure

The packages are layers, from the bottom up.

| Package | Contents |
|---|---|
| `workspaces` | The files of the workspace (`Workspace`), with their text (`SourceFile`) and their parse (`ParsedFile`). `normalizedUri` gives one form of the URI of a file. |
| `resolution` | The names of one module. `ModuleNames` finds the definitions, and `RuleOccurrences` resolves each name in a rule to a `Target`. |
| `indexes` | `Index` holds the names of all the modules, and answers the requests for definitions and references. |
| `diagnostics` | The errors of the parser and the compiler as LSP diagnostics, and the `Debouncer`. |
| `keywords` | The keywords of Rego v1. |
| `hovers`, `outlines` | The hovers and the document symbols. `signature` gives the signature of a builtin. |
| `completions` | The completion items at a position. |
| `formats` | The edit that formats a document. |
| `renames` | The range and the edits of a rename. |
| `rego4k.lsp` | The server (`RegoLanguageServer`), its services, and `main`. |

### Tests

The tests start the server and an lsp4j client in the same process, connected by pipes (`sessions/LspSession.kt`). A test
for each feature examines it on small workspaces. `RenamesTest` applies the edits of each rename and compares the new texts.

`OpaModulesTest` opens the modules of each case of OPA's conformance suite as a workspace. Each case must have no
diagnostics. The test sends each kind of request at the start of each word, and no request may fail. `LongInputsTest`
sends the requests on a module with chains of 20000 operators, on a stack of 512 KB, in a time limit of 5 s.
