# capabilities

The contract tests of the capabilities of OPA ([`modules/opa`](../../modules/opa/README.md)). Each capability has one
suite of cases, written one time against its interface. Each engine that has the capability runs each case. Thus the
engines agree with each other, and with OPA.

It is a separate module because it needs all the engines at the same time, and no library module may depend on all
of them.

## The cases

A case (`Case`) states a fact about OPA 1.23.0: a call of the capability, and its outcome. The outcome is a result, or
the errors of Rego of the `OpaException`, each as `file:row: code: message`. OPA's command line is the reference, so
each case holds for `Opa.cli()`.

If an engine gives another outcome, the case names the engine and the reason in `differences`. Then the test of that
engine checks that the outcome is still different. If the difference goes away, the test fails, and you remove the
difference from the case.

## The engines

`Engines` lists the engines of each capability:

| Engine | What it runs |
|---|---|
| `opa command line` | `Opa.cli()` with the opa binary |
| `opa server` | `OpaServer` against `opa run --server`, with `Opa.cli()` for `WasmBuilding` |
| `rego4k server` | `OpaServer` against rego4k's server with `OpaApi`, in the process. Its activation reloads the default bundle. |
| `rego4k embedded` | `Toolchain.embedded` with the pure builtins of OPA and the YAML builtins |

The engines that need the opa binary use `OPA_BIN` or `.bench-tools/opa`. Without a binary, their tests do not run.

## The differences that the tests found

| Case | Engines | Reason |
|---|---|---|
| A conflict | `rego4k server`, `rego4k embedded` | The message of a conflict has no values and no locations. OPA 1.23.0 gives `rule data.authz.conflict produced conflicting values:` and a line for each value, with its location. |
| One expression with the value `false` | `rego4k server`, `rego4k embedded` | A query with one expression, for example `1 == 2`, has no solution in rego4k. OPA's `rego` package captures the value of the expression, and gives one solution with no bindings. |
| A strict builtin error in a query | `opa server` | OPA's Query API ignores the parameter `strict-builtin-errors`. The command line and rego4k obey it. |
| The explanation of a document | `rego4k embedded` | The explanation shows the query of rego4k, `__result__ = data.authz.traced`. OPA shows `data.authz.traced = _`. |

## Dependencies

- For the tests only: the engines of [`modules/opa`](../../modules/opa/README.md), and the pure builtins and the YAML
  builtins of rego4k for `Toolchain.embedded` and rego4k's server, [`rego4k-server-policies`](../../modules/server/policies/README.md),
  and the OkHttp client of http4k (`org.http4k:http4k-client-okhttp`) for `opa run --server`.
