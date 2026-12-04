# Build a custom decision server

The decision server of rego4k serves [OPA](https://www.openpolicyagent.org)'s REST API on [http4k](https://www.http4k.org/), a Kotlin library for HTTP,
so an OPA client works with it.

You build it from **modules**, and your application gets only the code and the dependencies of the modules that it
uses. Use it in these cases:

- Other services call your policies **over HTTP**.
- You want **signed decisions** or the **debugger** behind your own authentication.

Each block of Kotlin on this page is a part of a complete program in [`site/examples`](site/examples/src/main/kotlin/rego4k/examples/server), and the test
`ServerGuideTest` runs it.

## Add the dependencies

Choose the modules with the dependencies of the application. **[`rego4k-server-policies`](/docs/modules/#rego4k-server-policies)** serves OPA's API, and
brings [`rego4k-server-core`](/docs/modules/#rego4k-server-core), the base of the server.

```gradle server-build-file
```

## Start a server with OPA's API

**`HostedBundles`** holds the bundles of the server and the `Rego` that evaluates them. **`OpaApi.module`** serves
`GET /health`, `GET /bundles`, the Data API, the Query API and the read part of the Policy API.

```kotlin server-start
```

With the port 8181, an OPA client then calls the server exactly as it calls OPA:

```sh
curl -X POST localhost:8181/v1/data/authz/allow -d '{"input": {"method": "GET", "user": {"roles": ["viewer"]}}}'
```

`HostedBundles` can host **more than one bundle**. Give the others by name: each has the same API below
`/bundles/{name}`.

- **`bundles.reload(name)`** reads a bundle again.
- **`bundles.reloadEvery(period, scheduler, failed)`** reads each bundle on an interval.
- A bundle that **fails to load** keeps its policy.

## Authenticate each request

The server does not authenticate a request itself. **Your filter** wraps the routes of each module. For **signed
decisions**, the filter also names the **principal** that sent the request:

```kotlin server-authentication
```

## Add the modules that you need

Each module is a **`ServerModule`**. All the modules share one `HostedBundles`, so they see the same bundles and the
same `Rego`. **`GET /openapi.json`** describes the routes of all the modules.

```kotlin server-modules
```

- **`SignedDecisions.module`** serves `POST /v1/signed/data/{path}`. The response is a
  [DSSE](https://github.com/secure-systems-lab/dsse) envelope, a standard format for a signed message. The envelope
  holds an [in-toto](https://in-toto.io/) statement, the attestation format of the in-toto supply chain framework. See
  [Signed decisions](/signed-decisions/) and [the format of a signed decision](/decision/v1/).
- **`DebuggerModule.module`** serves the debugger below `/debugger`, with the bundles of the server. See
  [The debugger and the demo](/guides/debugger/).
- **`ApiDocs.module`** serves `GET /openapi`, an HTML page of the OpenAPI descriptions with no JavaScript. Put it
  **first** in the list, because it reads the descriptions of the modules after it.

## Write a module of your own

A module has a **name** and **contract routes**. This module adds a route that reads the default bundle again:

```kotlin server-own-module
```

Use the lenses, the bodies and `ApiError` of **`rego4k.server.api`**. A route that throws an `ApiError` or a
`RegoException` gets **OPA's error body**.

## Serve the server below a path of your application

The routes of the server start at `/`. **`Mount`** serves them below a path of a host application, behind its filters:

```kotlin server-mount
```

`Mount` removes the **prefix** from each request. The modules use no absolute URLs and no global state.

## Run the server without code

**`rego4k run --server`** runs the server with OPA's builtins and the flags of `opa run --server`. Flags of rego4k
add the other modules.

From the repository, with [just](https://just.systems/), a command runner:

```sh
just server ./bundle 8181
just cli
rego4k run --server -b bundle.tar.gz --with-docs --with-debugger --with-shaking \
  --signing-key leaf.key --signing-algorithm ES256 --signing-chain chain.pem
rego4k run --server -b bundle.tar.gz --budget-time 2s --budget-steps 100000
```

`--budget-time` and `--budget-steps` limit each evaluation. Give them if the policies or the inputs come from people
that you do not trust.

See the README of [`modules/cli/server`](modules/cli/server/README.md) for all the flags.

See the README of [`modules/server`](modules/server/README.md) for the options and the external dependencies of each
module. The README of [`rego4k-server-policies`](/docs/modules/#rego4k-server-policies) lists the parts of OPA's REST API
that the server copies.
