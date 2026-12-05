# rego4k-http4k-json

`rego4k-http4k-json` converts between the nodes of an http4k `Json` and the `Value`s of `rego4k-core`.

## JSON documents

The engine works on `Value`s. It does not read the JSON of the application. Convert the documents at the edge:
- `Json<NODE>.toValue(node)` gives the `Value` of a JSON node. Use it for the input and the data.
- `Json<NODE>.source(node)` gives a `Source` of a JSON tree, for a lazy input (see `Prepared.recorded`). A node becomes a
  `Value` only when the policy reads it. `AutoMarshallingJson<NODE>.sourceOf(value)` writes an object with the converter of
  the application first, for example Jackson or Kondor.
- `Json<NODE>.parseValue(text)` gives the `Value` of JSON text, as the `Json` parses it.
- `Json<NODE>.fromValue(value)` gives the JSON node of a `Value`. Use it for the results. Sets become arrays.

```kotlin
import rego4k.http4k.fromValue
import rego4k.http4k.parseValue

val input = Moshi.parseValue(requestBody)
val result = policy.eval("data.authz", input)?.let { Moshi.fromValue(it) }
```

The functions work with each http4k `Json`, for example `Moshi`, `KondorJson()`, `Gson` and `Jackson`.

Each number keeps the digits that the JSON library gives. Kondor, Gson and Jackson keep all the digits of a large
integer. Moshi's parser reads an integer larger than a `Long` as a `Double`, so it loses the last digits, for example
`12345678901234567890` becomes `12345678901234567000`. If your input has such integers, use another library.

## Why it is a separate module

http4k already abstracts away the JSON implementations. This module takes advantage of that.
Thus it supports all the JSON libraries that http4k supports (Moshi, Kondor, Gson, Jackson, ...), now and in the future.
We do not write the same adapter layer again ourselves.

The application keeps its JSON library. Only an application that uses this module gets http4k.

The module is not in [`builtins`](../builtins/README.md), because it has no builtins. The `http.send` builtin on an
http4k `HttpHandler` is [`rego4k-builtins-http4k-send`](../builtins/http4k-send/README.md). The two modules
are separate, because an application can convert JSON with http4k and not send requests, or the opposite.

## Dependencies

- [`rego4k-core`](../core/README.md) (`api`).
- http4k-format-core (`org.http4k:http4k-format-core`, `api`). Also add the http4k format of your JSON library,
  for example `http4k-format-jackson`.
