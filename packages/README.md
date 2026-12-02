# packages

The modules of the rego4k library. Each directory with a `build.gradle.kts` is one module, and it is published as
`rego4k-<path>`, with `-` between the parts of its path. The modules that check the library (the fuzz gate, the
benchmark, mutation testing) are in `verification/`, not here.

The bounded contexts:
- [`core`](core/README.md): the Rego engine. It parses, compiles and evaluates Rego, and it holds the API of values and
  builtins. It has no builtins of its own and few dependencies.
- [`builtins`](builtins/README.md): the builtins of OPA's library, divided by kind and by dependency.
- [`bundles`](bundles/README.md): OPA bundles: read, write, shake, hash, sign and verify.
- [`signing`](signing/README.md): the cryptography that bundle signing and decision signing share.
- [`decisions`](decisions/README.md): signed decisions, which a reader can verify and reproduce.
- [`http4k`](http4k/README.md): rego4k and http4k: JSON at the edge, and `http.send` on an `HttpHandler`.
- [`lsp`](lsp/README.md): a language server for Rego.
- [`debugger`](debugger/README.md): a policy debugger in the browser.

A module depends only on the modules that it needs, so that an application gets only the code and the dependencies
that it uses.
