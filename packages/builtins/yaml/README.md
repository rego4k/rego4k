# rego4k-builtins-yaml

`rego4k-builtins-yaml` holds OPA's `yaml.*` builtins: `yaml.unmarshal`, `yaml.marshal` and `yaml.is_valid`.

## Contents

`Builtins.yaml` holds the three builtins. Add them to the builtins of an engine:

```kotlin
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml

val rego = Rego(Builtins.stdlib + Builtins.yaml)
```

Other parts of rego4k use `yaml.unmarshal` if the engine has it:
- The parser reads `# METADATA` annotation blocks with it. Without it, a block is a parse error that names `rego4k-builtins-yaml`.
- `http.send` decodes YAML responses with it. Without it, `http.send` does not decode the body.
- `rego4k-bundles-core` reads `data.yaml` and `data.yml` files with it.

## Why it is a separate module

This module is the only module that depends on snakeyaml. snakeyaml has a large CVE surface.
If an application does not need YAML, it does not get the dependency.

## Dependencies

- [`rego4k-core`](../../core/README.md) (`api`).
- snakeyaml-engine (`org.snakeyaml:snakeyaml-engine`).
