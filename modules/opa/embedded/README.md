# rego4k-opa-embedded

`rego4k-opa-embedded` gives the `Toolchain` with rego4k in the process: `Toolchain.embedded(rego)`. It has the
capabilities that rego4k shares with OPA: `Evaluation`, `Checking`, `Formatting`, `Parsing` and `BundleBuilding`. It
needs no OPA.

## Contents

- `Toolchain.embedded(rego)`: the `Toolchain` of the engine `rego`. `EmbeddedToolchain` is its class.

```kotlin
val engine: Toolchain = Toolchain.embedded(Rego(Builtins.stdlib + Builtins.yaml))
val allowed = engine.data(bundle, "authz/allow", input).result
```

Give the `Rego` the builtins of OPA that the policies need. A YAML data file and a `# METADATA` block need the
`yaml.unmarshal` builtin of [`rego4k-builtins-yaml`](../../builtins/yaml/README.md). With a `RegoCache` in the `Rego`,
a bundle that does not change compiles only one time.

| Capability | rego4k |
|---|---|
| `Evaluation.query` | `Bundle.compile`, then `Rego.Policy.prepare` and `Prepared.result` with the data of the bundle |
| `Evaluation.data` | The same, with the query `__result__ = data["authz"]["allow"]` for the path `authz/allow` |
| `Checking.check` | `Bundle.compile`. It gives the errors of Rego of the parse and the compile. |
| `Formatting.format` | `Formatter.format` of [`rego4k-formatter`](../../formatter/README.md) |
| `Parsing.parse` | The parser of the `Rego`, and `AstJson` |
| `BundleBuilding.build` | The modules, the data of the bundle in one `data.json`, and the manifest of `opa build` |

An error of Rego becomes an `OpaException` with the errors of the `RegoException`. An error of a bundle, for example a
package outside the roots, becomes an `OpaException` with one error that has no code, as in OPA.

## The differences from OPA

The contract tests in [`verification/capabilities`](../../../verification/capabilities/README.md) find these
differences:
- A query with one expression has no solution if the value of the expression is `false`, for example `1 == 2`. OPA
  gives one solution with no bindings. The evaluator of rego4k evaluates a query as the language specifies it, and OPA's
  `rego` package captures the value of the expression.
- The message of a conflict has no values and no locations. OPA 1.23.0 adds a line for each value, with its location.
- The explanation of `Evaluation.data` shows the query `__result__ = data.authz.allow`. OPA shows `data.authz.allow = _`.

## Why it is a separate module

See the [README of `opa`](../README.md#why-the-modules-are-separate). It has no OPA and no HTTP client, so an
application that uses only rego4k does not get them.

## Dependencies

- [`rego4k-opa-core`](../core/README.md) (`api`).
- [`rego4k-formatter`](../../formatter/README.md).
- No third-party libraries.
