# rego4k docs

## I want to

- **Evaluate a policy** in my Kotlin service: [Make an engine](/docs/engine/#make-an-engine), then
  [the forms of a result](/docs/queries/#the-forms-of-a-result).
- **Load policies** from a directory: [Compile the modules](/docs/engine/#compile-the-modules).
- **Load a bundle**: [Read and compile a bundle](/docs/bundles/#read-and-compile-a-bundle).
- **Convert JSON** from [http4k](https://www.http4k.org) to a value: [From JSON](/docs/values/#from-json).
- **Convert Kotlin data** to a value: [From Kotlin data](/docs/values/#from-kotlin-data).
- **Use the regex semantics of [OPA](https://www.openpolicyagent.org)** (RE2): [The differences](/docs/opa/#the-differences).
- **Sign each decision**, and verify it with cosign: [Sign a decision](/docs/signing/#sign-a-decision), then
  [Verify and reproduce a decision](/docs/signing/#verify-and-reproduce-a-decision).
- **Step through a policy** in the browser: [Run the debugger alone](/docs/debugger/#run-it-alone).
- **Shrink a bundle** to the rules of its entrypoints: [Tree shaking](/docs/bundles/#tree-shaking).
- **Run my Rego tests** in JUnit: [In JUnit](/docs/testing/#in-junit).
- **Test `http.send`** with no network: [`http.send` in a test](/docs/testing/#httpsend-in-a-test).
- **Add a builtin** of my own: [A builtin of your own](/docs/builtins/#a-builtin-of-your-own).
- **Host policies** on a decision server: [The hosted bundles](/docs/server/#the-hosted-bundles).
- **Replace the `opa` command line**: [Run it](/docs/cli/#run-it).
- **Replace a part** of the engine: [Replace a part](/docs/engine/#replace-a-part).
- **Decorate a part** of the engine: [Decorate a part](/docs/engine/#decorate-a-part).

## The code on these pages

Each block of Kotlin and Rego on these pages is a part of a program in
[`site/examples`](site/examples/README.md). The generator of the site reads the lines between `// example <name>` and
`// example end` from the program. Below each block, a link goes to these lines on GitHub. A test runs each program
and examines its result, in each build. Thus a page cannot show code that does not compile, or code that gives another
result. A test of the site fails if a page of the docs has a block of Kotlin or Rego that is not from `site/examples`.

The programs read the policy of the guides, `authz.rego`. An admin can do anything, and a viewer can read:

```rego guide-policy
```


## The sections

| Section | Content |
|---|---|
| [Modules](/docs/modules/) | Each module: what it does, its Maven coordinates, its dependencies and its README. |
| [Rego and its parts](/docs/engine/) | The engine, its parser, compiler, evaluator and cache, and how to replace or decorate each part. |
| [Values and conversion](/docs/values/) | The documents as `Value`s, and their conversion from Kotlin data and JSON. |
| [Queries and results](/docs/queries/) | `allowed`, `eval`, `query`, `prepare` and `result`, errors, and the trace of a query. |
| [Builtins](/docs/builtins/) | The sets of builtins, the three kinds, and builtins of your own. |
| [Bundles](/docs/bundles/) | Read, compile and write a bundle, tree shaking, and signed bundles. |
| [Tests of Rego](/docs/testing/) | `TestRunner`, the report of `opa test`, JUnit, and `http.send` in a test. |
| [The decision server](/docs/server/) | `DecisionServer`, its modules, the hosted bundles and `Mount`. |
| [Signed decisions and inputs](/docs/signing/) | Sign a decision, verify it, reproduce it, and sign an input. |
| [The debugger](/docs/debugger/) | The debugger alone, on your pages, and on the decision server. |
| [The command line](/docs/cli/) | `rego4k` and the commands of `opa`, and a command line with your own builtins. |
| [OPA and rego4k](/docs/opa/) | The capabilities of OPA as interfaces, and the differences from OPA. |

The README of each module has the details of the module, for example its packages, its tests and its dependencies.
[Modules](/modules/) lists them.
