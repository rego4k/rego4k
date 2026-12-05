package rego4k.sources.lazies

import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.SetV
import rego4k.values.Value

/** This value with no lazy parts. It reads each lazy part in full. */
fun Value.complete(): Value = when {
    !deferred -> this
    this is Arr -> Arr(items.map { it.complete() })
    this is Obj -> Obj(entries.map { (key, value) -> key.complete() to value.complete() })
    this is SetV -> SetV(map { it.complete() })
    else -> this
}
