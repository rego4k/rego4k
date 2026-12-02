# rego4k-builtins-impure

`rego4k-builtins-impure` holds the impure builtins of OPA's standard library: `Builtins.impure`. An impure builtin
depends on more than its arguments and the timestamp of the query: on the network, on randomness, on the host or on
the time zone data (see "A query result can be reproduced" in the [README of rego4k](../../../README.md)).

```kotlin
import rego4k.impure.impure
import rego4k.stdlib.stdlib

val rego = Rego(Builtins.stdlib + Builtins.impure)
```
