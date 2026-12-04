# builtins

The builtins of OPA's standard library, for `rego4k-core`. The core has no builtins of its own: an application gives
a `Builtins` value to `Rego`, for example `Rego(Builtins.stdlib.all(Re2Engine))`.

The pure builtins need a regex engine, because some of them compile a regex. The application must choose one:
- `Re2Engine` of [`re2`](re2/README.md) gives OPA's regex behaviour.
- `JavaRegexEngine` of [`stdlib-pure`](stdlib-pure/README.md) uses `java.util.regex` and needs no dependency. It
  differs from OPA in syntax, in semantics and in running time.

The modules divide the library by the kind of each builtin and by its dependencies:
- [`stdlib`](stdlib/README.md): all the builtins of OPA's library that rego4k has (`Builtins.stdlib.all(regex)`). It
  depends on `stdlib-pure`, `stdlib-provided`, `stdlib-impure` and `yaml`.
- [`stdlib-pure`](stdlib-pure/README.md): the pure builtins (`Builtins.stdlib.pure(regex)`). A pure builtin depends
  only on its arguments.
- [`stdlib-provided`](stdlib-provided/README.md): the provided builtins (`Builtins.stdlib.provided`). A provided builtin
  also reads a value that the runtime provides: the time of the query, the time zone data, the local zone or the
  runtime. The query records each value that it reads, so its result can be reproduced.
- [`stdlib-impure`](stdlib-impure/README.md): the impure builtins (`Builtins.stdlib.impure`): randomness and the
  network. This module also holds OPA's conformance suite and the cases of rego4k, because its tests have the full library.
- [`yaml`](yaml/README.md): the `yaml.*` builtins (`Builtins.yaml`), with snakeyaml. Separate, so that an application
  without YAML does not get the dependency.
- [`re2`](re2/README.md): `Re2Engine`, the RE2 regex engine, which gives OPA's regex behaviour. Separate, so that an
  application that chooses `JavaRegexEngine` does not get the dependency.
- [`http4k-send`](http4k-send/README.md): an `http.send` builtin that sends each request to an http4k
  `HttpHandler` (`Builtins.httpSend(handler)`). Separate, so that an application without http4k does not get the
  dependency.

A later builtin replaces an earlier one with the same name, so an application adds a set after
`Builtins.stdlib.pure(regex)`.
