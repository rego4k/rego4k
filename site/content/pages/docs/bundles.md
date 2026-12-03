# Bundles

A bundle holds the policy and the data of one deployment, as OPA's bundles do: the modules, the data files
(`data.json` and `data.yaml`), a `.manifest` with the roots and the revision, and `policy.wasm` files.
`rego4k-bundles-core` reads, compiles and writes bundles, and does tree shaking. `rego4k-bundles-signing` verifies and
signs them.

## Read and compile a bundle

`Bundle.read` reads a directory or a `.tar.gz` file. `compile` compiles the modules with an engine, and checks the
roots of the manifest. `data` gives the data files as one document, at the paths of their directories. Give the data
to each query.

```kotlin docs-bundles-read
```

`Bundle.read` checks the paths, the manifest, the `wasm` entries and the modules at duplicate paths, as OPA does, with
the messages of OPA. A bundle can also have example inputs, the files `examples/<name>.input.json` in any directory.
OPA ignores these files. The [debugger](/guides/debugger/) offers them as inputs.

## Write a bundle

`write` writes a `.tar.gz` file. The archive is deterministic: the same bundle gives the same bytes. `hash` gives the
SHA-256 hash of the contents, with or without the `revision` of the manifest. A signed decision names the policy by
this hash.

```kotlin docs-bundles-write
```

## Tree shaking

`shake` keeps only the rules and the data that the entrypoints can reach, and lists the builtins that the shaken
bundle needs. `shakeDryRun` shows the lines that tree shaking keeps, deletes and adds in each file, with no change to
the bundle. The decision server shows the dry run as a page (see [The decision server](/guides/server/)).

```kotlin docs-bundles-shake
```

The README of [`rego4k-bundles-core`](modules/bundles/core/README.md#tree-shaking) tells which rules and data tree
shaking keeps, and how it treats the `policy.wasm` files. With `--wasm`, `rego4k shake` builds new wasm modules with
`opa build -t wasm`.

## Signed bundles

`rego4k-bundles-signing` verifies and signs bundles with the algorithms and the options of OPA: the keys by key ID, the
scope, `exclude_files`, and signer and verifier plugins. `SignedBundle.read` verifies a bundle, as OPA does with a
`signing` configuration. `writeSigned` signs a bundle and writes it.

```kotlin docs-bundles-sign
```

`Bundle.read` rejects a signed bundle, because it cannot verify it. The README of
[`rego4k-bundles-signing`](modules/bundles/signing/README.md) lists the algorithms and the keys.
