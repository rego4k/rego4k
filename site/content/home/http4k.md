Calling OPA from an [http4k](https://www.http4k.org) application means deploying a **second process**, with its own port and its own authentication.

In rego4k, each part of the decision server is its own http4k **`ServerModule`**, in its own Maven module: OPA's REST API, signed decisions, the debugger, tree shaking and the API docs. Pick the ones you want, and **`Mount`** each one below a path of your application, behind your own filters. Each module has typed contract routes and an **OpenAPI** description.

Your application does not have to be an http4k server. http4k's [bridge modules](https://www.http4k.org/ecosystem/http4k/reference/bridge/) hand requests from Spring, Ktor, Micronaut, Helidon, Vert.x, Ratpack, Jakarta or a servlet container to http4k routes. Thus the modules run inside the **server that you already have**.

The pages are **rendered on the server** with kotlinx.html, and [Datastar](https://data-star.dev) patches them in the browser. The browser runs only Datastar's small script, so a new look is a change to Kotlin and CSS.

- **`PageFrame`** puts a page inside your own layout and navigation.
- **`DebuggerComponents`** has one function for each part of the page, with a typed model. Thus a subclass of `DefaultComponents` can redraw one part and keep the rest.
- The **colours and fonts** are CSS variables. The demo maps them to the design of rego4k.dev.

We chose http4k and Datastar because they share the aims of rego4k:

- as few **dependencies** as possible;
- simple code;
- a small surface for **CVEs**;
- parts that you **extend** instead of fork.

`http4k-core` depends only on the Kotlin standard library and two small libraries of Fork Handles (`result4k` and `values4k`). The same collection gives rego4k its parser, `parser4k`. Datastar is one script of **14 KB** when compressed.

[`rego4k-http4k-json`](/docs/modules/#rego4k-http4k-json) converts the nodes of any http4k **`Json`**, such as Moshi, Kondor or Gson, to the values of rego4k. `http.send` runs on an http4k **`HttpHandler`**. Thus the unit tests for `http.send` give the policy a handler in memory, and production gives it an HTTP client.

**Replace it:** a `ServerModule` is a name, contract routes and a filter. Mount your own next to the modules of rego4k.
