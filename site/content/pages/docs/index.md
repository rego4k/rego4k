# rego4k docs

The docs are the technical reference of rego4k: the engine and its parts, the values, the queries, the builtins, the
bundles, the servers, the tests, the command line, and the relation to OPA. The guides show one task from start to
end. The docs tell how each part works, and how to replace it.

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

| Section | What it tells |
|---|---|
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
