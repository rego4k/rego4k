# Values and conversion

The documents of Rego are values: the input, the data and each result. In rego4k, a document is a `Value` of
`rego4k.values`.

The engine does not read JSON or Kotlin data. **Convert** them to values at the **edge** of the application.

## The kinds of values

| Kind | Rego | Kotlin data (`toKotlin`) |
|---|---|---|
| `Null` | `null` | `null` |
| `Bool` | `true`, `false` | `Boolean` |
| `Num` | `1`, `2.5`, `1e3` | `BigDecimal` |
| `Str` | `"text"` | `String` |
| `Arr` | `[1, 2]` | `List` |
| `Obj` | `{"a": 1}` | `Map`, in the order of the keys |
| `SetV` | `{1, 2}` | `Set` |

The values are **immutable**, and they have the **total order** of [OPA](https://www.openpolicyagent.org): null < boolean < number < string < array <
object < set.

- A `Num` is an exact `BigDecimal`, so `1 == 1.0`. It keeps the **text** of a number from JSON or Rego, for example
  `1.0` or `1E2`, as OPA does.
- A `Str` is a sequence of **bytes**, as in Go, and its `value` is the text.
- A **key** of an `Obj` can be any value.

Comparison, hash codes and conversion use **loops**, not recursion, so a value can have any **depth**.

## From Kotlin data

`Value.of` converts maps, lists and other iterables, sets, strings, numbers, booleans and `null`.

- A `Value` in the data **stays** as it is.
- `Value.of("method" to "GET")` makes an **object** from its entries, as a map of the entries gives it.
- Other data gives an `IllegalArgumentException`.

`toKotlin` converts a value **back**:

```kotlin docs-values-kotlin
```

## From JSON

`JsonReader` and `JsonWriter` of core read and write JSON text, with the results of **Go's `encoding/json`** in OPA. A
number stays **exact**, and an error has the **message of Go**, for example `unexpected end of JSON input`.

The builtins use this reader, so their results do not change with the JSON library of the application.

[`rego4k-http4k-json`](/docs/modules/#rego4k-http4k-json) converts the nodes of an [http4k](https://www.http4k.org) `Json`, for example Moshi, Kondor or
Gson. Thus the application keeps its **JSON library**.

- `parseValue` reads JSON text.
- `toValue` converts a node.
- `fromValue` gives a node. A **set** becomes an array, and a **key** that is not a string becomes its JSON text.

```kotlin docs-values-json
```

## The text of a value

`toString` of a value gives its **Rego text**, for example `{"roles": {"admin"}}` for an object with a set.

A string with bytes that are **not UTF-8** shows each such byte as U+FFFD. The builtins that read the bytes, for example
`base64.encode`, read the **bytes** of the `Str`.
