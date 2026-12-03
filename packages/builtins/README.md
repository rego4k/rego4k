# builtins

The builtins of OPA's standard library, for `rego4k-core`. The core has no builtins of its own: an application gives
a `Builtins` value to `Rego`, for example `Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml)`.

The modules divide the library by the kind of each builtin and by its dependencies:
- [`stdlib-pure`](stdlib-pure/README.md): the pure builtins (`Builtins.stdlib`). A pure builtin depends only on its
  arguments.
- [`stdlib-provided`](stdlib-provided/README.md): the provided builtins (`Builtins.provided`). A provided builtin also
  reads a value that the runtime provides: the time of the query, the time zone data, the local zone or the runtime.
  The query records each value that it reads, so its result can be reproduced.
- [`stdlib-impure`](stdlib-impure/README.md): the impure builtins (`Builtins.impure`): randomness and the network.
  This module also holds OPA's conformance suite and the cases of rego4k, because its tests have the full library.
- [`yaml`](yaml/README.md): the `yaml.*` builtins (`Builtins.yaml`), with snakeyaml. Separate, so that an application
  without YAML does not get the dependency.
- [`re2`](re2/README.md): the regex builtins with the RE2 engine (`Builtins.re2`), which give OPA's regex behaviour.
  Separate, because `Builtins.stdlib` uses `java.util.regex`, which needs no dependency.
- [`http4k-http-send`](http4k-http-send/README.md): an `http.send` builtin that sends each request to an http4k
  `HttpHandler` (`Builtins.httpSend(handler)`). Separate, so that an application without http4k does not get the
  dependency.

A later builtin replaces an earlier one with the same name, so an application adds a module after `Builtins.stdlib`.
