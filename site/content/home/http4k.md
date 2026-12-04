The servers and the debugger of rego4k are [http4k](https://www.http4k.org) routes in your own application, so your policies need no **second process** with its own port and its own authentication.

- **Pick the routes.** Each part of the decision server is an http4k `ServerModule` in its own Maven module: OPA's REST API, signed decisions, the debugger, tree shaking and the API docs. `Mount` puts one below a path of your application, behind your own filters.
- **Bridge to your server.** http4k's [bridge modules](https://www.http4k.org/ecosystem/http4k/reference/bridge/) hand requests from Spring, Ktor, Micronaut, Helidon, Vert.x, Ratpack, Jakarta or a servlet container to the modules.
- **Reskin with Datastar.** The server renders the pages with kotlinx.html, and [Datastar](https://data-star.dev) patches them in the browser. `PageFrame`, `DebuggerComponents` and CSS variables change the look.
- **JSON with Moshi, Kondor or Gson.** [`rego4k-http4k-json`](/docs/modules/#rego4k-http4k-json) converts any http4k `Json` to the values of rego4k.
- **Test `http.send` in memory.** `http.send` runs on an http4k `HttpHandler`, so a unit test gives the policy a handler in memory.
- **Few dependencies.** `http4k-core` needs only the Kotlin standard library, `result4k` and `values4k`. Datastar is one script of **14 KB** when compressed.

<p><a class="cta-link" href="/docs/server/#why-http4k-and-datastar"><span aria-hidden="true">→</span>Why we chose http4k and Datastar</a></p>

**Replace it:** a `ServerModule` is a name, contract routes and a filter. Mount your own next to the modules of rego4k.
