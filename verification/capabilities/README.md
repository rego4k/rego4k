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

The engines that need the opa binary use `OPA_BIN` or `.bench-tools/opa`. Without a binary, their tests do not run.

## Dependencies

- For the tests only: the engines of [`modules/opa`](../../modules/opa/README.md).
