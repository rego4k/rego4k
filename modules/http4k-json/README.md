# rego4k-http4k-json

`rego4k-http4k-json` converts between the nodes of an http4k `Json` and the `Value`s of `rego4k-core`.

## JSON documents

The engine works on `Value`s. It does not read the JSON of the application. Convert the documents at the edge:
- `Json<NODE>.toValue(node)` gives the `Value` of a JSON node. Use it for the input and the data.
- `Json<NODE>.parseValue(text)` gives the `Value` of JSON text, as the `Json` parses it.
- `Json<NODE>.fromValue(value)` gives the JSON node of a `Value`. Use it for the results. Sets become arrays.

```kotlin
import rego4k.http4k.fromValue
import rego4k.http4k.parseValue

val input = Jackson.parseValue(requestBody)
val result = policy.eval("data.authz", input)?.let { Jackson.fromValue(it) }
```

The functions work with each http4k `Json`, for example `Jackson`, `Gson` and `Moshi`.

## Why it is a separate module

http4k already abstracts away the JSON implementations. This module takes advantage of that.
Thus it supports all the JSON libraries that http4k supports (Jackson, Gson, Moshi, Kondor, ...), now and in the future.
We do not write the same adapter layer again ourselves.

The application keeps its JSON library. Only an application that uses this module gets http4k.

The module is not in [`builtins`](../builtins/README.md), because it has no builtins. The `http.send` builtin on an
http4k `HttpHandler` is [`rego4k-builtins-http4k-send`](../builtins/http4k-send/README.md). The two modules
are separate, because an application can convert JSON with http4k and not send requests, or the opposite.

## Dependencies

- [`rego4k-core`](../core/README.md) (`api`).
- http4k-format-core (`org.http4k:http4k-format-core`, `api`). Also add the http4k format of your JSON library,
  for example `http4k-format-jackson`.
