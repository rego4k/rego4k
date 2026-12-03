# rego4k-bundles-core

`rego4k-bundles-core` reads and writes OPA bundles. A bundle holds the policy and the data of one deployment.

## Contents

- `Bundle.read` reads a bundle from a `.tar.gz` file or from a directory.
- `Bundle.write` writes a bundle as a deterministic `.tar.gz` file.
- `Bundle.shake` does tree shaking. It makes a bundle with only the rules and the data that an entrypoint can reach.
  It also lists the builtins that the shaken bundle needs. See [Tree shaking](#tree-shaking).
- `Bundle.hash` gives the SHA-256 hash of the contents of a bundle, with or without the `revision` of the manifest.
- If the `Rego` has a `RegoCache`, `Bundle.compile` compiles the same modules only one time. The key of a bundle is the
  key of its modules, not `Bundle.hash`. See the [core README](../../core/README.md#the-key). `Bundle.compile` checks the
  roots of the manifest against the packages of the compiled policy, so a cache hit does not parse the modules. If the
  compile fails, `Bundle.compile` parses and checks each module, so the errors are in the order of the modules.

A bundle gives the modules for `Rego.compile` and the data document for the evaluation.
To read a signed bundle, verify it with [`rego4k-bundles-signing`](../signing/README.md). `Bundle.read` rejects it, because it cannot verify it.

```kotlin
val bundle = Bundle.read(File("bundle.tar.gz").inputStream())
val rego = Rego(Builtins.stdlib + Builtins.yaml)
val policy = bundle.compile(rego)
val allowed = policy.eval("data.authz.allow", input, bundle.data(rego))
```

A bundle can have example inputs: files `<name>.input.json` in a directory `examples`, at any depth, for example
`billing/examples/large.input.json`. This is a convention of rego4k, and OPA ignores these files. `Bundle.exampleInputs`
holds them, and the [policy debugger](../../server-debugger/README.md) offers them as inputs.

A bundle can have `policy.wasm` files, as `opa build -t wasm` writes them. rego4k does not run them, but it keeps them,
and it checks the `wasm` entries of the manifest as OPA does.

YAML data files and `# METADATA` blocks need the `yaml.unmarshal` builtin. See [`rego4k-builtins-yaml`](../../builtins/yaml/README.md).
With `Rego(builtins, parser = Parser(metadataBlocks = MetadataBlocks.COMMENTS))`, the `# METADATA` blocks stay comments and need no builtin.
Shake a bundle with the same option as the engine that uses the shaken bundle: with `COMMENTS`, tree shaking does not
move a block to the rule that it belongs to.

## Tree shaking

`Bundle.shake` gives a `ShakenBundle`. It has the shaken `bundle`, and the names of the `builtins` that an engine needs
to compile the shaken bundle, to read its data and to evaluate its entrypoints. Give the engine only these builtins,
with `Builtins.only`. Then a policy cannot call a builtin that the entrypoints do not use, for example `http.send`.

```kotlin
val all = Builtins.stdlib + Builtins.yaml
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
- **Wasm modules in tree shaking.** A shaken bundle keeps each `policy.wasm` with no change. rego4k does not compile Rego
  to WebAssembly, so it cannot make a smaller wasm module. Also, the manifest of the shaken bundle names each wasm module,
  and OPA rejects a bundle without the wasm modules that its manifest names. Thus the hash of a shaken bundle changes
  when a `policy.wasm` changes, also if the change has no effect on the entrypoints.

## Why it is a separate module

The engine does not need bundles to evaluate Rego. This module keeps [`rego4k-core`](../../core/README.md) tight.
If an application does not use bundles, it does not get this code.

## Dependencies

- [`rego4k-core`](../../core/README.md) (`api`).
- No third-party libraries. The module reads and writes `.tar.gz` files with the JDK only.
