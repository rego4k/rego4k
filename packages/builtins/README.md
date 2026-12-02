# builtins

The builtins of OPA's standard library, for `rego4k-core`. The core has no builtins of its own: an application gives
a `Builtins` value to `Rego`, for example `Rego(Builtins.stdlib + Builtins.impure + Builtins.yaml)`.

The modules divide the library by the kind of each builtin and by its dependencies:
- [`stdlib-pure`](stdlib-pure/README.md): the pure builtins (`Builtins.stdlib`). A pure builtin depends only on its
  arguments and on the timestamp of the query, so its result can be reproduced.
- [`stdlib-impure`](stdlib-impure/README.md): the impure builtins (`Builtins.impure`): randomness, the network, the
  host and the time zone data. This module also holds OPA's conformance suite and the cases of rego4k, because only it
  has the full library.
- [`yaml`](yaml/README.md): the `yaml.*` builtins (`Builtins.yaml`), with snakeyaml. Separate, so that an application
  without YAML does not get the dependency.
- [`re2`](re2/README.md): the regex builtins with the RE2 engine (`Builtins.re2`), which give OPA's regex behaviour.
  Separate, because `Builtins.stdlib` uses `java.util.regex`, which needs no dependency.

A later builtin replaces an earlier one with the same name, so an application adds a module after `Builtins.stdlib`.
