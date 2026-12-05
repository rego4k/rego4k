# Bundles

A bundle is how [OPA](https://www.openpolicyagent.org) packages everything for one deployment: the modules, the data
files (`data.json` and `data.yaml`), a `.manifest` with the roots and the revision, and sometimes a `policy.wasm`.

rego4k uses the same format. [`rego4k-bundles-core`](/docs/modules/#rego4k-bundles-core) reads, compiles, writes and
shakes bundles, and [`rego4k-bundles-signing`](/docs/modules/#rego4k-bundles-signing) verifies and signs them.

## Read and compile a bundle

`Bundle.read` takes a **directory** or a `.tar.gz` file. You can then compile it, and get its data:

```kotlin docs-bundles-read
```

`data` gives you all the data files as **one document**, at the paths of their directories. Remember to pass it to each
query.

We check what OPA checks: the paths, the manifest and its **roots**, the `wasm` entries, and modules at duplicate paths.
If something's wrong, you'll get **OPA's message**.

You can also put **example inputs** in a bundle, as `examples/<name>.input.json` in any directory. OPA ignores these
files, but the [debugger](/docs/debugger/) offers them as inputs.

## Write a bundle

`write` makes a `.tar.gz` file. It's **deterministic**, so the same bundle always gives the same bytes.

`hash` gives you the **SHA-256 hash** of the contents. You can leave out the `revision` of the manifest, if you don't
want a new revision to look like a new policy. A **signed decision** names its policy by this hash.

```kotlin docs-bundles-write
```

## Tree shaking

Bundles often contain a lot of shared rules that a service never uses. `shake` keeps only the **rules and the data**
that your entrypoints can reach. You can give it **one or more entrypoints**, for example every decision that a service
evaluates. It also lists the **builtins** that the shaken bundle needs.

```kotlin docs-bundles-shake
```

If you want to see what would happen first, `shakeDryRun` shows the lines it would **keep**, **delete** and **add** in
each file, without changing the bundle. And if you're wondering why a rule is still there, `keptRules` tells you which
**entrypoints reach it**.

The decision server can show all of this as a page (see [The decision server](/docs/server/)), where you add and remove
entrypoints and click **Shake**. You can [try it in the demo](https://demo.rego4k.dev/shaking/), on two decisions that
share some rules of a library.

rego4k can't compile Rego to WebAssembly, but `opa` can. `rego4k shake --wasm` builds **new wasm modules** with `opa
build -t wasm`.

The README of [`rego4k-bundles-core`](/docs/modules/#rego4k-bundles-core) explains exactly which rules and data we keep,
and what happens to the `policy.wasm` files.

## Signed bundles

If your bundles travel through systems that you don't control, sign them.
[`rego4k-bundles-signing`](/docs/modules/#rego4k-bundles-signing) has the **algorithms and the options of OPA**: the
keys by key ID, the scope, `exclude_files`, and signer and verifier plugins.

`writeSigned` **signs** a bundle and writes it. `SignedBundle.read` **verifies** one, as OPA does with a `signing`
configuration.

```kotlin docs-bundles-sign
```

You can't read a signed bundle with the ordinary `Bundle.read`. It can't verify the signature, so it **rejects** the
bundle.

The README of [`rego4k-bundles-signing`](/docs/modules/#rego4k-bundles-signing) lists the algorithms and the keys.
