# The decision server

If other services need decisions from your policies, you can run a decision server. Ours has
**[OPA](https://www.openpolicyagent.org)'s REST API**, so an OPA client works with it.

You **compose** it from modules in your own application, so you only get the code and the dependencies that you use. If
you're starting from scratch, [Build a custom decision server](/guides/server/) takes you through it step by step.

## The hosted bundles

`HostedBundles` holds the **bundles** that you serve, and the **one engine** that evaluates them all. There's a
**default bundle** at OPA's paths, and you can add others **by name**, which appear below `/bundles/{name}`.

You give each bundle a **function that reads it**, so that the server can read it again later:

```kotlin docs-server-bundles
```

`reload` reads one bundle again now, and `reloadEvery` reloads each bundle on your application's own **scheduler**. If
the new version can't be read or compiled, the server **keeps the policy** that it has.

## The modules

A `DecisionServer` is an **authentication filter** and a list of `ServerModule`s. These are the modules we ship:

| Module | Artifact | The routes |
|---|---|---|
| `OpaApi.module(bundles)` | [`rego4k-server-policies`](/docs/modules/#rego4k-server-policies) | OPA's Data API, Query API and Compile API, the read part of its Policy API, `/health` and `GET /bundles`. |
| `SignedDecisions.module(bundles, key)` | [`rego4k-server-signing`](/docs/modules/#rego4k-server-signing) | `/v1/signed/data/...`: signed decisions. See [Signed decisions and inputs](/docs/signing/). |
| `DebuggerModule.module(bundles)` | [`rego4k-server-debugger`](/docs/modules/#rego4k-server-debugger) | The debugger below `/debugger`. See [The debugger](/docs/debugger/). |
| `TreeShaking.module(bundles)` | [`rego4k-server-shaking`](/docs/modules/#rego4k-server-shaking) | The dry run of tree shaking, as JSON (`/v1/shaking`) and as a page below `/shaking`. |
| `ApiDocs.module()` | [`rego4k-server-docs`](/docs/modules/#rego4k-server-docs) | A page at `/openapi` with the OpenAPI descriptions of the server. Put it first. |

```kotlin docs-server-modules
```

The server doesn't authenticate requests itself. That's the job of your **authentication filter**, which wraps the
routes of each module and `GET /openapi.json`. For a **signed decision**, it also has to name the **principal** of the
request.

`GET /openapi.json` describes the routes that the modules add to the server. The debugger has its own description, at
`/debugger/openapi.json`.

## Unsafe builtins on the Query and Compile APIs

A query on the **Query API** or the **Compile API** comes from a client, not from your bundle. So the server **refuses**
a query that calls `http.send`, at any depth, as OPA does. Without this, any caller could make the server fetch a URL
and read the response: a request to an internal service, a cloud metadata endpoint or another host behind your firewall
(SSRF).

If every caller is already trusted, you can turn the restriction off with `OpaApi.module(bundles,
UnsafeBuiltins.DANGEROUSLY_ALLOW_ALL)`, or with the flag `--dangerously-allow-unsafe-queries` of `rego4k run --server`.
A client query can then call `http.send`. Turn it on only when you trust every caller, and pair it with a **filter** on
the `http.send` `HttpHandler` that allows only the hosts a query may reach.

`UnsafeBuiltins(names)` also lets you **restrict more builtins**, for example `net.lookup_ip_addr`.

## A module of your own

You can add your own module to the list. It has a **name**, some [http4k](https://www.http4k.org) **contract routes**,
and a **filter** if you need one.

You'll probably want your routes to look like the rest of the API. The lenses, the bodies and `ApiError` of
`rego4k.server.api` give you OPA's **bodies and errors**, and a route that throws an `ApiError` or a `RegoException`
gets OPA's **error body**. There's an example in [the guide](/guides/server/#write-a-module-of-your-own).

## In a host application

The routes start at `/`, but you can put the server **below any path** of an existing application with `Mount`, for
example `Mount("/tools/policies/opa", server).route`.

`Mount` removes the **prefix** from each request, and the modules use no absolute URLs and no global state. So they work
the same wherever you put them, behind the filters of your application.

## On the command line

If you don't need to write any code, `rego4k run --server` runs the server with the main **flags of `opa run
--server`**. It also has flags of its own that add the other modules. See [The command line](/docs/cli/).

The README of [`server`](modules/server/README.md) lists the **external dependencies** of each module.

## Why http4k and Datastar

We chose [http4k](https://www.http4k.org) and [Datastar](https://data-star.dev) because they want the same things as we
do: few **dependencies**, simple code, a small surface for **CVEs**, and parts that you **extend** instead of fork.

`http4k-core` depends only on the Kotlin standard library and two small libraries of [Fork
Handles](https://github.com/fork-handles/forkhandles)
([`result4k`](https://github.com/fork-handles/forkhandles/tree/trunk/result4k) and
[`values4k`](https://github.com/fork-handles/forkhandles/tree/trunk/values4k)). That's also where rego4k gets its
parser, [`parser4k`](https://github.com/fork-handles/forkhandles/tree/trunk/parser4k). And Datastar is one script of
**14 KB** when compressed.

http4k gives our modules typed **contract routes** with an **OpenAPI** description. It also makes `http.send` easy to
test, because a policy can send its requests to an **`HttpHandler`**. That's a handler in memory in a unit test, and an
HTTP client in production.

With Datastar, we can **render the pages on the server** with kotlinx.html, and patch them in the browser. So if you
want to change how they look, you only need Kotlin and CSS:

- **`PageFrame`** puts a page inside your own layout and navigation.
- **`DebuggerComponents`** has one function for each part of the page, with a typed model. A subclass of
  `DefaultComponents` can redraw one part and keep the rest.
- The **colours and fonts** are CSS variables. The demo maps them to the design of rego4k.dev.
