# rego4k-http4k

`rego4k-http4k` connects rego4k to http4k:
- It converts between the nodes of an http4k `Json` and the `Value`s of `rego4k-core`.
- It has an `http.send` builtin that sends each request to an http4k `HttpHandler`.

## JSON documents

The engine works on `Value`s. It does not read the JSON of the application. Convert the documents at the edge:
- `Json<NODE>.toValue(node)` gives the `Value` of a JSON node. Use it for the input and the data.
- `Json<NODE>.fromValue(value)` gives the JSON node of a `Value`. Use it for the results. Sets become arrays.

```kotlin
import rego4k.http4k.fromValue
import rego4k.http4k.toValue

val input = Jackson.toValue(Jackson.parse(requestBody))
val result = policy.eval("data.authz", input)?.let { Jackson.fromValue(it) }
```

The functions work with each http4k `Json`, for example `Jackson`, `Gson` and `Moshi`.

## `http.send` on an `HttpHandler`

`Builtins.httpSend(handler)` gives an `http.send` builtin that sends each request of a policy to `handler`. It replaces
the `http.send` of `Builtins.impure` ([`rego4k-builtins-stdlib-impure`](../builtins/stdlib-impure/README.md)), which uses `java.net.http`. Add it after `Builtins.impure`, because a later builtin
replaces an earlier builtin with the same name.

In a test, give an in-memory handler. Then a policy that calls `http.send` runs in the same process, with no network:

```kotlin
import rego4k.http4k.httpSend

val users = routes("/users/{id}" bind GET to {
    Response(OK).header("Content-Type", "application/json").body("""{"admin": true}""")
})
val rego = Rego(Builtins.stdlib + Builtins.httpSend(users))
```

In production, give an http4k client, with filters for authentication, time-outs and metrics:

```kotlin
val client = ClientFilters.BearerAuth(token)
    .then(JavaHttpClient(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()))
val rego = Rego(Builtins.stdlib + Builtins.yaml + Builtins.httpSend(client))
```

`http.send` is impure: its result depends on the handler, not only on its arguments. Thus a query that calls it cannot
be reproduced from its input and data. See "A query result can be reproduced" in the [README of rego4k](../../README.md).

### The same results as OPA

The builtin copies OPA 1.23.0 and the Go HTTP client of OPA:
- **The request object.** It has the same fields as in OPA, and the same checks and error messages. The builtin reads the
  fields in the order of their names, as OPA does, so the first error is the same. It uses `method` (in upper case),
  `url`, `headers` (with Go's canonical names), `body` (as Go's JSON text) or `raw_body`, `enable_redirect`,
  `force_json_decode`, `force_yaml_decode`, `raise_error`, `max_retry_attempts` and `cache_ignored_headers`.
- **The URL.** The builtin reads the URL with the port of Go's `url.Parse` in `rego4k-builtins-stdlib-pure`, with Go's
  errors. The handler gets the URL that Go sends: the scheme, the host, the port, the escaped path and the query, without
  the user and the fragment. As in Go, the user becomes an `Authorization` header (`Basic`), if the request has no such
  header. A scheme that is not `http` or `https`, a URL without a host, and a port larger than 65535 are network errors,
  as in Go. An error has the URL as Go writes it, with `***` in place of the password.
- **The response object.** `status` (for example `"200 OK"`), `status_code`, `body`, `raw_body`, and `headers` with the
  names in lower case and a list of values for each name.
- **The body.** The builtin decodes the body as JSON if the `Content-Type` is `application/json` or
  `application/...+json`, as Go's `mime.ParseMediaType` reads it. It decodes the body as YAML if the `Content-Type` has
  `application/yaml` or `application/x-yaml` in it. For YAML, it uses the `yaml.unmarshal` builtin of the engine
  (`rego4k-builtins-yaml`). Without that builtin, the body is null. Thus this module does not need snakeyaml.
- **The errors.** With `raise_error: false`, an error is the object `{"status_code": 0, "error": {"code": ..., "message": ...}}`,
  with OPA's code and message. Some messages have the location of the call, as in OPA.
- **The redirects.** If `enable_redirect` is true, the builtin follows a redirect as Go does: the method and the body
  after 301, 302, 303, 307 and 308, the headers that Go removes, `Host` and `Referer`.
- **The retries.** After a failure of the handler, the builtin tries again `max_retry_attempts` times, with OPA's delays.
- **The cache of a query.** The same request in one query gives the same response or the same error, and the handler
  gets it only one time. As in OPA, the cache keeps the errors and the responses with some status codes, for example
  200 and 404, but not 500.

The handler fails if it throws an exception, or if it gives a response with a client generated status, for example
`Status.CONNECTION_REFUSED` or `Status.CLIENT_TIMEOUT` from an http4k client. The builtin gives a failure as OPA gives
a network error (`eval_http_send_network_error`), but the text after the URL is the description of the status or the
message of the exception, not Go's text.

### The fields that the handler decides

Some fields of the request object configure a network client. The handler is the client, so it decides these items:
- **TLS** (`tls_*`). The handler has its own TLS configuration, for example the `SSLContext` of its `HttpClient`. The
  builtin examines the types of these fields, as OPA does, but it does not read the certificates, the files or the
  environment variables that they name. Thus a policy cannot read a file or an environment variable of the host.
- **The time-out** (`timeout`). The handler has its own time-outs. The builtin examines the syntax of the field, as OPA
  does, but it does not use the value. OPA's default time-out is 5 s.
- **The cache across queries** (`cache`, `force_cache`, `force_cache_duration_seconds` and `caching_mode`). The builtin
  has no cache across queries, as `opa eval` has none. It examines `cache` and `force_cache`, as OPA does. To cache
  responses across queries, give the handler a caching filter.

### Differences from OPA

- **A method that http4k does not have.** OPA changes the method to upper case, and Go sends each method that is an
  HTTP token, for example `PROPFIND`, `MKCOL` or `M-SEARCH`. An http4k `Method` is an enum, and a `Request` has only a
  `Method`. No header or other field of a `Request` can give a different method to the handler. Thus the builtin
  cannot send such a method. It gives a network error, for example `Propfind "http://h/x": http4k has no method
  "PROPFIND"`, at the place where Go sends the request: after all the checks of OPA and of Go. The builtin does not
  send a different method, for example in an `X-HTTP-Method-Override` header, because the server would then get a
  request that OPA does not send. The methods of http4k are `GET`, `POST`, `PUT`, `DELETE`, `OPTIONS`, `TRACE`,
  `PATCH`, `PURGE`, `HEAD` and `QUERY`. A method that is not a token is an error of the builtin, with Go's message.
- A `unix://` URL (a Unix socket in OPA) is a network error, as other schemes that are not `http` or `https` are.
- The handler gets the host of a URL without Go's changes: Go sends a host that is not ASCII in punycode, and it sends
  a port with leading zeros, for example `0080`, as `80` to the dialer, but as `0080` in the `Host` header.
- The builtin does not add a `User-Agent` header. The client of the application can add one with a filter.
- OPA follows a loop of redirects until the time-out. The builtin stops at the 10th redirect, as Go usually does.
- The delays between the retries do not have OPA's random part of ±20 %.
- If `cache_ignored_headers` is in the request and `headers` is not an object, OPA 1.23.0 crashes. The builtin gives the
  error of the headers.

### Tests

`http-send.yaml` (next to the tests) holds the cases of `http.send`, with OPA's results. The queries call a test app.
`HttpSendOpaTest` compares the results with OPA, with the app on a server on localhost. It needs the opa binary in
`OPA_BIN` or in `.bench-tools/opa`. `HttpSendTest` compares the results with rego4k, with the app in memory.
`HttpSendHandlerTest` tests the failures of a handler, the retries and the examples of this README.

## Why it is a separate module

http4k already abstracts away the JSON implementations. This module takes advantage of that.
Thus it supports all the JSON libraries that http4k supports (Jackson, Gson, Moshi, Kondor, ...), now and in the future.
We do not write the same adapter layer again ourselves.

The application keeps its JSON library and its HTTP client. Only an application that uses this module gets http4k.

## Dependencies

- [`rego4k-core`](../core/README.md) (`api`).
- [`rego4k-builtins-stdlib-pure`](../builtins/stdlib-pure/README.md) (`implementation`), for its port of Go's
  `url.Parse`. An application that adds `Builtins.impure` already has it.
- http4k-core (`org.http4k:http4k-core`, `api`), for `HttpHandler`.
- http4k-format-core (`org.http4k:http4k-format-core`, `api`). Also add the http4k format of your JSON library,
  for example `http4k-format-jackson`.
