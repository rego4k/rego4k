# rego4k-bundles-core

`rego4k-bundles-core` reads and writes OPA bundles. A bundle holds the policy and the data of one deployment.

## Contents

- `Bundle.read` reads a bundle from a `.tar.gz` file or from a directory.
- `Bundle.write` writes a bundle as a deterministic `.tar.gz` file.
- `Bundle.shake` does tree shaking. It makes a bundle with only the rules and the data that an entrypoint can reach.
- `Bundle.hash` gives the SHA-256 hash of the contents of a bundle, with or without the `revision` of the manifest.

A bundle gives the modules for `Rego.compile` and the data document for the evaluation.
rego4k does not support these bundles: a bundle with v0 Rego, a signed bundle and a delta bundle.

```kotlin
val bundle = Bundle.read(File("bundle.tar.gz").inputStream())
val shaken = bundle.shake(Rego(Builtins.stdlib + Builtins.yaml), "authz/allow")
```

YAML data files and `# METADATA` blocks need the `yaml.unmarshal` builtin. See [`rego4k-yaml`](../../yaml/README.md).

## Why it is a separate module

The engine does not need bundles to evaluate Rego. This module keeps [`rego4k-core`](../../core/README.md) tight.
If an application does not use bundles, it does not get this code.

## Dependencies

- [`rego4k-core`](../../core/README.md) (`api`).
- No third-party libraries. The module reads and writes `.tar.gz` files with the JDK only.
