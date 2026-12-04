# The decision server

The decision server is an http4k server that hosts the policies of bundles, as [OPA](https://www.openpolicyagent.org)'s server
does. It has **OPA's REST API**, so an OPA client works with it.

An application **composes** the server from modules, and gets only the code and the dependencies of the modules that it
uses.

## The hosted bundles

`HostedBundles` holds the **bundles** of the server and **one engine**.

- It has a **default bundle**, at OPA's paths.
- It has other bundles **by name**, below `/bundles/{name}`.
- Each bundle has a **function that reads it**.

`reload` reads a bundle again. If the new bundle cannot be read or compiled, the server **keeps the policy** that it
has. `reloadEvery` reloads each bundle on a **scheduler** of the application.

```kotlin docs-server-bundles
```

## The modules

A `DecisionServer` has an **authentication filter** and a list of `ServerModule`s. A module has a **name**, the
**routes** that it adds to the one [http4k](https://www.http4k.org) contract of the server, and a **filter**. All the modules use the same
`HostedBundles`.

| Module | Artifact | The routes |
|---|---|---|
| `OpaApi.module(bundles)` | [`rego4k-server-policies`](/docs/modules/#rego4k-server-policies) | OPA's Data API and Query API, `/health` and `GET /bundles`. |
| `SignedDecisions.module(bundles, key)` | [`rego4k-server-signing`](/docs/modules/#rego4k-server-signing) | `/v1/signed/data/...`: signed decisions. See [Signed decisions and inputs](/docs/signing/). |
| `DebuggerModule.module(bundles)` | [`rego4k-server-debugger`](/docs/modules/#rego4k-server-debugger) | The debugger below `/debugger`. See [The debugger](/docs/debugger/). |
| `TreeShaking.module(bundles)` | [`rego4k-server-shaking`](/docs/modules/#rego4k-server-shaking) | The dry run of tree shaking, as JSON (`/v1/shaking`) and as a page below `/shaking`. |
| `ApiDocs.module()` | [`rego4k-server-docs`](/docs/modules/#rego4k-server-docs) | A page at `/openapi` with the OpenAPI descriptions of the server. Put it first. |

```kotlin docs-server-modules
```

The **authentication filter** wraps the routes of each module and `GET /openapi.json`. The server does not
authenticate a request itself. For a **signed decision**, the filter names the **principal** of the request.

`GET /openapi.json` describes the routes of **all the modules**.

## A module of your own

A module of the application is a `ServerModule` with **contract routes**. The lenses, the bodies and `ApiError` of
`rego4k.server.api` give the **bodies and the errors of OPA**.

A route that throws an `ApiError` or a `RegoException` gets the **error body of OPA**.
[Build a custom decision server](/guides/server/#write-a-module-of-your-own) has an example.

## In a host application

The routes start at `/`. `Mount` serves the server **below a path** of a host application, for example
`Mount("/tools/policies/opa", server).route`. It removes the **prefix** from each request.

The modules use no absolute URLs and no global state, so the server works **below any path**, behind the filters of
the host.

## On the command line

`rego4k run --server` runs the server with the **flags of `opa run --server`**, and flags of rego4k add the other
modules. See [The command line](/docs/cli/).

The README of [`server`](modules/server/README.md) lists the **external dependencies** of each module.
