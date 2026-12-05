# site/examples

The complete programs of each page of https://rego4k.dev: the home page, the reference pages, the guides and the docs.
A page shows parts of a program. This module holds each program whole, with its imports and its policy files, so that
a reader can copy a working program, and not only a fragment.

## The programs

| Package | The guide | The program |
|---|---|---|
| `rego4k.examples` | All the guides | `policies/`: the policy of the guides, `authz.rego`, and its Rego tests. `policies` is its path. |
| `rego4k.examples.library` | [Use rego4k in an existing application](https://rego4k.dev/guides/library/) | `Authorization`, `BundleAuthorization`, `compileOrLog` and `cachedRego`. `main` runs them. |
| `rego4k.examples.server` | [Build a custom decision server](https://rego4k.dev/guides/server/) | The decision server, its authentication filter, its modules, a module of the application, and a host application. `main` starts the server on port 8181. |
| `rego4k.examples.debugger` | [The debugger and the demo](https://rego4k.dev/guides/debugger/) | The debugger alone, on the pages of a host application, and on the decision server. `main` starts the debugger on port 8182. |
| `rego4k.examples.junit` (tests) | [Test your Rego with JUnit](https://rego4k.dev/guides/junit/) | `PolicyTests`: the Rego tests of the policies as JUnit tests. |
| `rego4k.examples.home` | [The home page](https://rego4k.dev/) | The code of each band: the parsed expression, the shaken bundle of `bundle/`, the pure engine, the decorator of the parser, the admin application and the decision for the JSON of a request. |
| `rego4k.examples.why` | [Why rego4k](https://rego4k.dev/why/) | The shared rules of `lib/roles.rego` in a shaken bundle, the partial evaluation of `example.rego`, and `http.send` in memory. |
| `rego4k.examples.builtins` | [Builtins: pure, provided and impure](https://rego4k.dev/builtins/) | The sets and the kinds of the builtins, the rules of `kinds.rego` and `questions.rego`, the provided values and `http.send`. |
| `rego4k.examples.signeddecisions` | [Signed decisions](https://rego4k.dev/signed-decisions/) | A decision that the leaf key of the test certificates signs, that the root certificate verifies, and that the auditor reproduces. |
| `rego4k.examples.decision` | [The format of a signed decision](https://rego4k.dev/decision/v3/) | The in-toto statement of a signed decision. `StatementTest` holds the statement of the page, and compares its fields with a signed statement. |
| `rego4k.examples.divergences` (tests) | [Divergences from OPA](https://rego4k.dev/divergences/) | Each fragment of Rego of the page, in a test that evaluates it with rego4k and checks the result that the page states. |
| `rego4k.examples.docs.*` | [The docs](https://rego4k.dev/docs/) | One package for each page of the docs, for example `docs.engine` for "Rego and its parts". A test of each package runs its programs. |
| `rego4k.examples.java` | [Use rego4k from Java](https://rego4k.dev/guides/java/) | Java programs for the engine, values, JSON, custom builtins, bundles, lazy sources, signing, the decision server and JUnit (`EngineAndQueries`, `ValuesAndJson`, `CustomBuiltins`, `BundlesAndLazySources`, `SigningAndServer`, `TestingAndTools`). `JavaErgonomicsTest` runs them. |

Each code block of Kotlin or Rego of a page is the lines of a program or a test between `// example <name>` and
`// example end` (`#` in Rego). The generator of the site ([`site/content`](../content/README.md)) reads them from the
sources of this module. Below each block, a link goes to its lines on GitHub. A test of each package, for example
`LibraryGuideTest` or `HomeTest`, runs the program and examines the result that the page states. A package that holds
an example in a test, for example `rego4k.examples.divergences`, is marked "(tests)". Gradle runs the programs and the tests in the directory
of this module, so a program finds the policies at `src/main/kotlin/rego4k/examples/policies`.

The build files of the home page and of the guides are not programs. They are in the tests of `site/content`
(`BuildFilesTest`).

## Why it is a separate module

The examples are programs that a user writes, and the site is a generator of HTML. The programs need the modules of
the library as dependencies of their main source set, and the site needs only `rego4k-core`. A separate module also
keeps the programs small and alone, as a user sees them. The build does not publish the module.

## Dependencies

The modules of the library that the pages show, and `http4k-format-jackson`. The tests also use
`rego4k-testing-junit`.
