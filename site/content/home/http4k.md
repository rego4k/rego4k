The servers and the debugger of rego4k are [http4k](https://www.http4k.org) routes that you can include in your own
application.

- **Pick the routes.** Each part of the decision server is an http4k `ServerModule` in its own Maven module: OPA's REST API, signed decisions, the debugger, tree shaking and the API docs.
- **Bridge to your server.** http4k's [bridge modules](https://www.http4k.org/ecosystem/http4k/reference/bridge/) hand requests from Spring, Ktor, Micronaut, Helidon, Vert.x, Ratpack, Jakarta or a servlet container to the modules.
- **JSON with Moshi, Kondor or Gson.** [`rego4k-http4k-json`](/docs/modules/#rego4k-http4k-json) converts any http4k `Json` to the values of rego4k.
- **Test `http.send` in memory.** `http.send` runs on an http4k `HttpHandler`, so a unit test gives the policy a handler in memory.
- **Less dangerous `http.send`.** The same `HttpHandler` means you choose what a policy can reach: wrap it in any http4k `Filter` to allow only the hosts and endpoints you trust, so a policy can't make the server call anything else.
- **Few dependencies.** `http4k-core` needs only the Kotlin standard library, `result4k` and `values4k`. Datastar is one script of **14 KB** when compressed.
- **Reskin with Datastar.** The server renders the pages with `kotlinx.html`, using [Datastar](https://data-star.dev) attributes for reactivity. You can use `PageFrame` or `DebuggerComponents`, CSS variables, or write your own frontend entirely as long as it's compatible with our Datastar endpoints and signals.

<p><a class="cta-link" href="/docs/server/#why-http4k-and-datastar"><span aria-hidden="true">→</span>Why we chose http4k and Datastar</a></p>
