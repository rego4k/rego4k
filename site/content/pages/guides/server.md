# Build a custom decision server

If other services call your policies over HTTP, they probably expect [OPA](https://www.openpolicyagent.org)'s REST API.
rego4k's decision server speaks the same API, so an OPA client works with it.

But it's also a part of your own application. You can put it behind your own authentication, and add things like signed
decisions or the debugger.

The server is built from modules on top of [http4k](https://www.http4k.org/), a Kotlin library for HTTP. You only get the
code and the dependencies of the modules that you use.

The Kotlin on this page comes from [a complete program](site/examples/src/main/kotlin/rego4k/examples/server).

## Add the dependencies

[`rego4k-server-policies`](/docs/modules/#rego4k-server-policies) serves OPA's API, and brings in
[`rego4k-server-core`](/docs/modules/#rego4k-server-core), the base of the server. Everything else is up to you.

```gradle server-build-file
```

## Start a server with OPA's API

You need two things: `HostedBundles`, which holds your bundles and the `Rego` that evaluates them, and `OpaApi.module`,
which serves them.

```kotlin server-start
```

On port 8181, an OPA client can call it exactly as it calls OPA:

```sh
curl -X POST localhost:8181/v1/data/authz/allow -d '{"input": {"method": "GET", "user": {"roles": ["viewer"]}}}'
```

You get the Data API, the Query API, the Compile API and the read part of the Policy API, along with `GET /health` and
`GET /bundles`.

A server can host **more than one bundle**. Give the others by name, and each gets the same API below `/bundles/{name}`.

When a bundle changes, call `bundles.reload(name)` to read it again. Or let
`bundles.reloadEvery(period, scheduler, failed)` read every bundle on an interval. If a bundle fails to load, the server
keeps the policy it already has.

## Unsafe builtins on the Query and Compile APIs

The Query API and the Compile API take a query from the **client**, not from your bundle. By default the server
**refuses** a query that calls `http.send`, as OPA does. Otherwise any caller could make the server fetch a URL and read
the response: an internal service, a cloud metadata endpoint or another host behind your firewall (SSRF).

If every caller is already trusted, you can let a client query call `http.send`:

- In Kotlin, give `OpaApi.module(bundles, UnsafeBuiltins.DANGEROUSLY_ALLOW_ALL)`.
- On the command line, add the flag `--dangerously-allow-unsafe-queries`.

Turn it on only when you trust every caller. And pair it with a **filter** on the `http.send` `HttpHandler` that allows
only the hosts a query may reach, so a query can't reach the rest of your network.

## Authenticate each request

The server doesn't authenticate requests itself, because your application probably has its own way to do that. You pass in
a filter, and it wraps the routes of every module.

If you want **signed decisions**, the filter also needs to say which principal sent the request:

```kotlin server-authentication
```

## Add the modules that you need

Each part of the server is a `ServerModule`, and you pass the ones you want as a list. They all share one `HostedBundles`,
so they see the same bundles and the same `Rego`.

```kotlin server-modules
```

- `SignedDecisions.module` serves `POST /v1/signed/data/{path}`, which returns a signed decision: an
  [in-toto](https://in-toto.io/) statement in a [DSSE](https://github.com/secure-systems-lab/dsse) envelope. See
  [Signed decisions](/signed-decisions/) for what you can do with one, and
  [the format of a signed decision](/decision/v3/) for what's inside.
- `DebuggerModule.module` serves the debugger below `/debugger`, with the bundles of the server. See
  [The debugger and the demo](/guides/debugger/).
- `ApiDocs.module` serves `GET /openapi`, an HTML page that documents the API with no JavaScript. Put it **first** in the
  list, because it reads the descriptions of the modules after it.

You can also get the OpenAPI description as JSON, from `GET /openapi.json`. The debugger has its own, at
`/debugger/openapi.json`.

## Write a module of your own

You can add your own routes in the same way. A module is just a name and some http4k contract routes. This one adds a route
that reads the default bundle again:

```kotlin server-own-module
```

The lenses, the bodies and `ApiError` in `rego4k.server.api` are there for you to use too. If your route throws an
`ApiError` or a `RegoException`, the client gets OPA's error body.

## Serve the server below a path of your application

The routes of the server start at `/`, which is awkward if your application already has something there. `Mount` moves them
below a path of your choice, behind your own filters:

```kotlin server-mount
```

`Mount` removes the prefix from each request, and the modules use no absolute URLs, so they don't need to know where you
put them.

## Run the server without code

If you don't need to customise anything in Kotlin, `rego4k run --server` runs the server with OPA's builtins. It takes the
main flags of `opa run --server`, and some flags of its own that add the other modules.

You can try it from a clone of the repository with [just](https://just.systems/), a command runner:

```sh
just server ./bundle 8181
just cli
rego4k run --server -b bundle.tar.gz --with-docs --with-debugger --with-shaking \
  --signing-key leaf.key --signing-algorithm ES256 --signing-chain chain.pem
rego4k run --server -b bundle.tar.gz --budget-time 2s --budget-steps 100000
```

If the policies or the inputs come from people you don't trust, use `--budget-time` and `--budget-steps` to limit each
evaluation.

The README of [`modules/cli/server`](modules/cli/server/README.md) lists all the flags. For the options and the external
dependencies of each module, see the README of [`modules/server`](modules/server/README.md). The README of
[`rego4k-server-policies`](/docs/modules/#rego4k-server-policies) lists the parts of OPA's REST API that we support.
