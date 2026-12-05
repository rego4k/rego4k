# Values and conversion

Rego works with documents: the input, the data and each result. In rego4k, a document is always a `Value` from the
package `rego4k.values`.

The engine doesn't read JSON or Kotlin data itself. You **convert** them at the **edge** of your application, and this
page shows you how.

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

Values are **immutable**, and you can compare any two of them. They have the same **total order** as in
[OPA](https://www.openpolicyagent.org): null < boolean < number < string < array < object < set.

Some of them might surprise you if you're used to JSON:

- A `Num` is an exact `BigDecimal`, so `1 == 1.0`. It keeps the **text** of a number from JSON or Rego, for example
  `1.0` or `1E2`, as OPA does.
- A `Str` is a sequence of **bytes**, as in Go, and its `value` is the text.
- A **key** of an `Obj` can be any value.

A value can have any **depth**. Comparison, hash codes and conversion use loops instead of recursion, so they won't
overflow the stack.

## From Kotlin data

`Value.of` converts maps, lists and other iterables, sets, strings, numbers, booleans and `null`. `toKotlin` converts a
value **back**:

```kotlin docs-values-kotlin
```

If you give it pairs, like `Value.of("method" to "GET")`, you get an **object**. A `Value` inside your data **stays** as
it is. Anything else causes an `IllegalArgumentException`.

## From JSON

You have two ways to read JSON, and which one you want depends on whether your application already has a JSON library.

If it does, [`rego4k-http4k-json`](/docs/modules/#rego4k-http4k-json) works with any [http4k](https://www.http4k.org)
`Json`, for example Moshi, Kondor or Gson:

- `parseValue` reads JSON text.
- `toValue` converts a node.
- `fromValue` gives you a node. A **set** becomes an array, and a **key** that isn't a string becomes its JSON text.

If it doesn't, core has a `JsonReader` and a `JsonWriter` of its own. They give the results of **Go's `encoding/json`**
in OPA, with **exact** numbers, and with Go's error messages, such as `unexpected end of JSON input`.

```kotlin docs-values-json
```

The builtins always use core's reader, so your choice of JSON library never changes the result of a policy.

## The text of a value

`toString` gives you the **Rego text** of a value, for example `{"roles": {"admin"}}` for an object with a set.

If a string has bytes that are **not UTF-8**, you'll see each of them as U+FFFD. That's only the text, though. Builtins
that need the bytes, like `base64.encode`, still get the real ones.
