# OPA and rego4k

Your policies should give the same answer wherever you run them. rego4k evaluates Rego (v1 syntax) with the results of
OPA 1.23.0, and this page is about how close the two are, and how to use them together.

## The same results as OPA

rego4k passes all 2538 cases of [OPA's](https://www.openpolicyagent.org/) **v1 conformance suite**. We've added about
2400 more cases, and their expected results come from the **OPA binary**.

Before each commit, the **fuzz gate** also compares rego4k with the OPA binary on 4500 generated programs, and fails if
it finds a new difference. [Testing and verification](/verification/) describes everything we do, and when.

## The capabilities of OPA as interfaces

You might not want to choose between OPA and rego4k, or you might want to change your mind later.
[`rego4k-opa-core`](/docs/modules/#rego4k-opa-core) has the **capabilities of OPA as interfaces**, for example
`Evaluation`, `Checking`, `Formatting` and `WasmBuilding`. If you write your code against these, you can use **either of
them** as the engine:

| Engine | Module | What it is |
|---|---|---|
| `Opa.cli()` | [`rego4k-opa-command-line`](/docs/modules/#rego4k-opa-command-line) | The `opa` binary, with the JDK's `ProcessBuilder`. All the capabilities. |
| `OpaServer(handler)` | [`rego4k-opa-server`](/docs/modules/#rego4k-opa-server) | OPA's REST API, through an http4k `HttpHandler`: an OPA server, or the decision server of rego4k. |
| `Toolchain.embedded(rego)` | [`rego4k-opa-embedded`](/docs/modules/#rego4k-opa-embedded) | rego4k in the process: the capabilities that rego4k shares with OPA. |

```kotlin docs-opa-toolchain
```

We run the same **contract tests** for each capability against every engine (`verification/capabilities`). The README of
[`opa`](modules/opa/README.md) shows which engine has which capabilities.

## The differences

There are some cases where rego4k gives a **different result** from OPA on purpose. [Divergences from
OPA](/divergences/) lists them all with their reasons, along with the **faults of OPA** that we do or don't copy.

There are also **features of OPA** that rego4k doesn't have, such as v0 Rego and delta bundles. Those are in
[Gaps](/gaps/).

Watch out for **regexes**. They use the engine that you give to `Builtins.Pure.stdlib(regex)`, and only `Re2Engine` has
the semantics of OPA (**RE2**). See [Builtins](/docs/builtins/).
