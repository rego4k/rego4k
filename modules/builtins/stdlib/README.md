# rego4k-builtins-stdlib

`rego4k-builtins-stdlib` gives all the builtins of OPA's library that rego4k has, in one `Builtins` value.

## Contents

`Builtins.stdlib.all(regex)` holds these sets of builtins, in this order:
- `Builtins.stdlib.pure(regex)` of [`rego4k-builtins-stdlib-pure`](../stdlib-pure/README.md).
- `Builtins.stdlib.provided` of [`rego4k-builtins-stdlib-provided`](../stdlib-provided/README.md).
- `Builtins.stdlib.impure` of [`rego4k-builtins-stdlib-impure`](../stdlib-impure/README.md).
- `Builtins.yaml` of [`rego4k-builtins-yaml`](../yaml/README.md).

You must give a regex engine. The builtins that compile a regex use it:
- `Re2Engine` of [`rego4k-builtins-re2`](../re2/README.md) gives OPA's regex behaviour.
- `JavaRegexEngine` of `rego4k-builtins-stdlib-pure` uses `java.util.regex`. It differs from OPA in syntax, in
  semantics and in running time. The README of `rego4k-builtins-re2` gives the differences.

```kotlin
import rego4k.full.all
import rego4k.re2.Re2Engine
import rego4k.stdlib.stdlib

val rego = Rego(Builtins.stdlib.all(Re2Engine))
```

`http.send` of `Builtins.stdlib.impure` sends each request with `java.net.http`. For `http.send` on an http4k
`HttpHandler`, add `Builtins.httpSend(handler)` of [`rego4k-builtins-http4k-send`](../http4k-send/README.md) after
`Builtins.stdlib.all(regex)`.

## Why it is a separate module

`Builtins.stdlib.all(regex)` needs each set of builtins, and thus each module of a set. The modules of the sets do not
depend on each other, except on `rego4k-builtins-stdlib-pure`. This module has no code of its own except the sum.
An application that needs only some sets depends on the modules of those sets.

## Dependencies

- [`rego4k-builtins-stdlib-pure`](../stdlib-pure/README.md) (`api`)
- [`rego4k-builtins-stdlib-provided`](../stdlib-provided/README.md) (`api`)
- [`rego4k-builtins-stdlib-impure`](../stdlib-impure/README.md) (`api`)
- [`rego4k-builtins-yaml`](../yaml/README.md) (`api`), with snakeyaml
