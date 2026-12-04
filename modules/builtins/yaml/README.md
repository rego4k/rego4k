# rego4k-builtins-yaml

`rego4k-builtins-yaml` holds OPA's `yaml.*` builtins: `yaml.unmarshal`, `yaml.marshal` and `yaml.is_valid`.

## Contents

`Builtins.yaml` holds the three builtins. Add them to the builtins of an engine:

```kotlin
import rego4k.re2.Re2Engine
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml

val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.yaml)
```

Other parts of rego4k use `yaml.unmarshal` if the engine has it:
- The parser reads `# METADATA` annotation blocks with it. Without it, a block is a parse error that names `rego4k-builtins-yaml`.
  With `Rego(builtins, parser = Parser(metadataBlocks = MetadataBlocks.COMMENTS))`, the blocks stay comments and the parser does not need it.
- `http.send` decodes YAML responses with it. Without it, `http.send` does not decode the body.
- `rego4k-bundles-core` reads `data.yaml` and `data.yml` files with it, and tree shaking writes them with `yaml.marshal`.
- `rego4k-bundles-signing` hashes the JSON text of a YAML data file. Thus the text of each number must be the text of OPA.

## How OPA does YAML

OPA 1.23.0 uses go-yaml v3 (`go.yaml.in/yaml/v3`), with some changes in `internal/yaml`. This module does the same steps:
1. `yaml.unmarshal` parses the first document into a tree of nodes (`nodes/`).
   The other documents must be well-formed too.
2. OPA changes the tree (`decoding/Normalize.kt`):
   - A plain timestamp, for example `2001-12-14`, stays a string.
   - Two merge keys `<<` in a mapping become one merge key with a sequence.
   - If two keys have the same JSON text, the first key gets the value of the last key.
3. The decoder of go-yaml makes Go values from the nodes (`decoding/Decoder.kt`). It resolves each plain scalar
   with the YAML 1.2 core schema and some YAML 1.1 forms (`scalars/Resolve.kt`):
   - `true`, `True` and `TRUE` are booleans. `yes`, `on` and `y` are strings.
   - `0x1F`, `0o17`, `017`, `0b101` and `1_000` are integers.
   - `1e400` is a string, because it is too large for a float64.
4. OPA writes the Go values as JSON text, and decodes the text (`decoding/Json.kt`). Thus `1.0` becomes `1`,
   `.5` becomes `0.5`, and `12345678901234567890123` becomes `1.2345678901234568e+22`.

`yaml.marshal` does these steps in the opposite direction (`encoding/`):
1. OPA writes the value as JSON text, and go-yaml decodes the text. Thus a number gets the type of its text.
2. The encoder of go-yaml writes the Go values with an indent of 2 (`encoding/Emitter.kt`, a port of libyaml's emitter).
   It quotes a string that looks like another value, for example `"yes"`, `"1"` and `"2001-12-14"`.

`yaml.is_valid` is true if `yaml.unmarshal` gives no error.

## Why snakeyaml reads the text

snakeyaml-engine scans and parses the text, and gives events. go-yaml ports libyaml, and libyaml and snakeyaml both
come from PyYAML. Thus they accept almost the same texts, and they find the same problems. `nodes/ParseErrors.kt`
gives the message of libyaml for each problem. `nodes/LibyamlScanner.kt` adds the checks of libyaml that snakeyaml
does not have. snakeyaml follows YAML 1.2, and libyaml follows YAML 1.1. In YAML 1.1, a NEL (U+0085), an LS (U+2028)
and a PS (U+2029) are line breaks. Thus `nodes/Documents.kt` gives snakeyaml a line feed for each of them.
libyaml keeps an LS or a PS in the value of a scalar, and it does not fold it into a space. `nodes/LibyamlScalars.kt`
ports the loops of libyaml that read the values of the scalars, and it reads them from the original text.

## Known differences from OPA

- snakeyaml rejects a tab after `:` (`a:\tb`). libyaml accepts it.
- libyaml has two other messages for a tab in an indentation.
- In a plain scalar, a line that starts with `---` or `...` ends the scalar in snakeyaml, also without a blank after
  it (`a`, a line break, `---x`). In libyaml, the line continues the scalar. Then rego4k gives an error.
- snakeyaml rejects a tab at the start of a line that continues a plain scalar. libyaml accepts it.
- libyaml accepts a `%YAML` directive after a document without `...`. snakeyaml does not.
- A key with the tag `!!timestamp` gives an error message with other text.
- go-yaml rejects a document with more than 10000 levels of nesting (`exceeded max depth of 10000`). rego4k accepts it.

## Why it is a separate module

This module is the only module that depends on snakeyaml. snakeyaml has a large CVE surface.
If an application does not need YAML, it does not get the dependency.

## Dependencies

- [`rego4k-core`](../../core/README.md) (`api`).
- snakeyaml-engine (`org.snakeyaml:snakeyaml-engine`).
