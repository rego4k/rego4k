# rego4k-bundles-core

`rego4k-bundles-core` reads and writes OPA bundles. A bundle holds the policy and the data of one deployment.

## Contents

- `Bundle.read` reads a bundle from a `.tar.gz` file or from a directory.
- `Bundle.write` writes a bundle as a deterministic `.tar.gz` file.
- `Bundle.shake` does tree shaking. It makes a bundle with only the rules and the data that an entrypoint can reach.
  It also lists the builtins that the shaken bundle needs. See [Tree shaking](#tree-shaking).
- `Bundle.shakeDryRun` shows what `Bundle.shake` does to each file, without a change to the bundle. See [A dry run](#a-dry-run).
- `Bundle.hash` gives the SHA-256 hash of the contents of a bundle, with or without the `revision` of the manifest.
- If the `Rego` has a `RegoCache`, `Bundle.compile` compiles the same modules only one time. The key of a bundle is the
  key of its modules, not `Bundle.hash`. See the [core README](../../core/README.md#the-key). `Bundle.compile` checks the
  roots of the manifest against the packages of the compiled policy, so a cache hit does not parse the modules. If the
  compile fails, `Bundle.compile` parses and checks each module, so the errors are in the order of the modules.

A bundle gives the modules for `Rego.compile` and the data document for the evaluation.
To read a signed bundle, verify it with [`rego4k-bundles-signing`](../signing/README.md). `Bundle.read` rejects it, because it cannot verify it.

```kotlin
val bundle = Bundle.read(Path.of("bundle.tar.gz"))          // a .tar.gz file or a directory
val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.yaml)
val policy = bundle.compile(rego)
val allowed = policy.allowed("data.authz.allow", input, bundle.data(rego))
```

A bundle can have example inputs: files `<name>.input.json` in a directory `examples`, at any depth, for example
`billing/examples/large.input.json`. This is a convention of rego4k, and OPA ignores these files. `Bundle.exampleInputs`
holds them, and the [policy debugger](../../server/debugger/README.md) offers them as inputs.

A bundle can name example entrypoints in the `metadata` of its `.manifest`, in the form of `opa build -e`:

```json
{"roots": ["httpapi"], "metadata": {"entrypoints": ["httpapi/authz/decision", "httpapi/authz/allow"]}}
```

`Manifest.exampleEntrypoints` reads them. The debugger and the tree shaking page offer them first, and use the first one
as the default. OPA keeps the `metadata` of a manifest and does not read it, so `opa build` and `opa run` accept the
bundle.

An example input can have a description in Markdown: a file `<name>.md` next to it, for example
`billing/examples/large.md`. `Bundle.exampleDescriptions` holds them, and the debugger shows the description with its
example. OPA ignores these files too, so `opa build`, `opa eval -b` and `opa run -b` accept the bundle. `opa build` does
not copy the example inputs and their descriptions into the bundle that it writes.

```text
billing/
  policy.rego
  examples/
    large.input.json    {"amount": 500}
    large.md            An amount **above** the limit. The policy denies it.
```

A bundle can have `policy.wasm` files, as `opa build -t wasm` writes them. rego4k does not run them, but it keeps them,
and it checks the `wasm` entries of the manifest as OPA does. By default, tree shaking does not keep them: see [Wasm modules](#wasm-modules).

YAML data files and `# METADATA` blocks need the `yaml.unmarshal` builtin. See [`rego4k-builtins-yaml`](../../builtins/yaml/README.md).
With `Rego(builtins, parser = Parser(metadataBlocks = MetadataBlocks.COMMENTS))`, the `# METADATA` blocks stay comments and need no builtin.
Shake a bundle with the same option as the engine that uses the shaken bundle: with `COMMENTS`, tree shaking does not
move a block to the rule that it belongs to.

## Tree shaking

`Bundle.shake` gives a `ShakenBundle`. It has the shaken `bundle`, and the names of the `builtins` that an engine needs
to compile the shaken bundle, to read its data and to evaluate its entrypoints. Give the engine only these builtins,
with `Builtins.only`. Then a policy cannot call a builtin that the entrypoints do not use, for example `http.send`.

```kotlin
val all = Builtins.Pure.stdlib(Re2Engine) + Builtins.yaml
val shaken = bundle.shake(Rego(all), "authz/allow")
val rego = Rego(all.only(shaken.builtins))
val allowed = shaken.bundle.compile(rego).eval("data.authz.allow", input, shaken.bundle.data(rego))
```

The list has these builtins:
- Each builtin that a kept rule names: a call, an operator (`+` is `plus`, `in` is `internal.member_2`), and the target
  or the value of a `with` modifier. This includes the calls in a template string, in a `print` call and in a function.
- `yaml.unmarshal`, if the parser reads a `# METADATA` block of a kept module, or if a kept data file is YAML.
- Each builtin that a builtin of the list calls. A builtin declares these builtins in `Builtin.calls`.
  For example, `http.send` calls `yaml.unmarshal` to decode a YAML response.

The list is for the entrypoints. If a query calls a builtin itself, for example `count(data.authz.deny)`, add that builtin.
A test in `rego4k-builtins-stdlib-impure` (`ShakenBuiltinsConformanceTest`) shakes each case of OPA's conformance suite, and
compares the results with all the builtins and with only the listed builtins.

### A dry run

`Bundle.shakeDryRun` gives a `DryRun`: for each module and each data file, the lines that the shaken bundle keeps,
deletes and adds, and its shaken text. A file that the shaken bundle does not have is removed, and each of its lines is
deleted. The `DryRun` also has the builtins of the shaken bundle, and the numbers of the kept, deleted and added lines and
of the kept and removed files. `Bundle.entrypoints` lists the paths of the packages and the rules of a bundle, in the
form that `Bundle.shake` accepts. `Bundle.keptRules` gives each rule that the shaken bundle keeps, with its rows and the
entrypoints that reach it. Thus a tool can show why a rule stays when you shake a bundle for more than one entrypoint.

```kotlin
val dryRun = bundle.shakeDryRun(rego, "authz/allow")
for (file in dryRun.files) println("${file.path}: ${file.deletedLines} lines deleted" + if (file.removed) ", removed" else "")
```

The shaken text is not always the original text with some lines deleted:
- A shaken module has a blank line between its parts: the `package` declaration, the imports and each kept rule.
- A `# METADATA` block in the body of a removed rule moves to the rule that it belongs to.
- A shaken JSON data file keeps the text of each kept value, but writes again the objects above them.
- A shaken YAML data file is new YAML text.

Thus the dry run compares the two texts line by line, as `diff` does. The kept lines are a longest sequence of lines that
the two texts have in common. Each other line of the original is deleted, and each other line of the shaken text is added.
The kept and the deleted lines give the original text, and the kept and the added lines give the shaken text. For
example, a file `roles/data.json` has the line `{"admins": ["alice"], "auditors": ["bob"]}`, and only `data.roles.admins` is
reachable. Then the dry run deletes that line, and adds the three lines of the new object. The module
[`rego4k-server-shaking`](../../server/shaking/README.md) shows a dry run of the bundles of a decision server as JSON and
in the browser.

### Wasm modules

A wasm module is a `policy.wasm` file that `opa build -t wasm` compiles from all the Rego of a bundle. rego4k cannot
compile Rego to WebAssembly, so it cannot shake a wasm module. Also, OPA rejects a bundle whose manifest names a wasm
module that the bundle does not have. Thus the parameter `wasm` of `Bundle.shake` has two options:

| Option | The shaken bundle | Its hash depends on |
|---|---|---|
| `WasmModules.DROP` (the default) | It has no wasm modules and no `wasm` entries in its manifest. It is a plain Rego bundle. | The reachable Rego and data, and the manifest. |
| `WasmModules.rebuiltBy(opa)`, in [`rego4k-opa-core`](../../opa/core/README.md) | A `WasmBuilding`, for example `Opa.cli()`, compiles the shaken Rego for the entrypoints. The shaken bundle gets the new wasm modules and their `wasm` entries. The other entries of the manifest do not change. | The same, and the version of OPA. |

```kotlin
val plain = bundle.shake(rego, "authz/allow").bundle
val withWasm = bundle.shake(rego, "authz/allow", wasm = WasmModules.rebuiltBy(Opa.cli())).bundle
```

The default is `DROP`, so that a shaken bundle depends only on the reachable Rego and data, and tree shaking needs no
OPA. If a bundle has no wasm modules, `Bundle.shake` does not use the option. To remove the wasm entries, `DROP` writes
the JSON of the manifest again, with the keys in order. If the manifest has no `wasm` member, it keeps its bytes.

`opa build -t wasm` removes the rules of each entrypoint from the Rego of its bundle, because the wasm module holds
them. Thus such a bundle has no Rego for a wasm entrypoint, and `Bundle.shake` throws a `BundleException` for that
entrypoint. Shake the bundle before `opa build -t wasm`, or shake a bundle that has the Rego and the wasm modules. To get
a bundle as `opa build -t wasm` writes it, give the shaken bundle to `Opa.buildWasm`:

```kotlin
val shaken = bundle.shake(rego, "authz/allow").bundle
val forOpa = Opa.cli().buildWasm(shaken, listOf("authz/allow"))
```

## Gaps

- **v0 Rego.** A bundle with `rego_version: 0` causes a `BundleException`. rego4k reads only Rego v1.
- **Delta bundles.** In OPA, a delta bundle is not a complete bundle: it is a set of changes to the data of a bundle that a running OPA already has. A bundle server sends delta bundles to OPA when the data changes often, so that OPA does not download the whole bundle again. rego4k is a library, not a server: it has no bundle service and no store of activated bundles. An application that uses rego4k loads a complete bundle, and it can change its data before the evaluation. Thus delta bundles have no use in rego4k.

## Differences from OPA

- **The order of errors.** If a bundle has more than one error, rego4k can report a different error first than OPA.
  OPA examines all the files when it reads a bundle. rego4k examines some files only when it needs them:
  1. `Bundle.read` examines the paths, the manifest, the `wasm` entries and the modules at duplicate paths.
     For these checks, it uses the order of OPA.
  2. `Bundle.compile` parses the modules, and examines the package of each module against the roots.
  3. `Bundle.data` parses the data files, merges them, and examines their paths against the roots.

  For example, OPA reports a module outside the roots before a bad `wasm` entry. `Bundle.read` reports the `wasm` entry,
  because it does not parse modules. The parser needs the builtins of a `Rego`, and `Bundle.read` has no `Rego`.

## Why it is a separate module

The engine does not need bundles to evaluate Rego. This module keeps [`rego4k-core`](../../core/README.md) tight.
If an application does not use bundles, it does not get this code.

## Dependencies

- [`rego4k-core`](../../core/README.md) (`api`).
- No third-party libraries. The module reads and writes `.tar.gz` files with the JDK only.
