Calling OPA from an http4k application means deploying a second process, with its own port and its own authentication. Each part of the rego4k decision server is an http4k `ServerModule`, with typed contract routes and an OpenAPI description. `Mount` serves OPA's REST API, signed decisions, the debugger or the API docs below a path of your application, behind your filters.

The debugger renders its HTML with kotlinx.html and Datastar. It keeps no state, because each step evaluates the query again. `PageFrame` puts it in your own page, with your navigation.

`rego4k-http4k-json` converts the nodes of any http4k `Json`, such as Jackson, Gson or Moshi, to the values of rego4k. `http.send` runs on an http4k `HttpHandler`, so the unit tests for `http.send` give the policy a handler in memory, and production gives it an HTTP client.
