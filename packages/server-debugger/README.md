# rego4k-server-debugger

`rego4k-server-debugger` puts the policy debugger of [`rego4k-debugger`](../debugger/README.md) on the decision server
of [`rego4k-server`](../server/README.md), below a path. The operator chooses it: a server without this module has no
debugger.

```kotlin
val server = DecisionServer(
    { Bundle.read(Path.of("bundle")) }, rego, signingKey, authentication,
    bundles = mapOf(BundleName("billing") to { Bundle.read(Path.of("billing")) }),
)
server.withDebugger("/debugger").asServer(SunHttp(8181)).start()
```

- `GET /debugger/` is the page of the debugger with its example. `GET /debugger` redirects to it, because the page
  sends each action to a path relative to its own URL.
- `GET /debugger/?bundle=billing&query=x%20%3A%3D%20data.billing.allow&input=%7B%22amount%22%3A%205%7D` is the page
  with the modules and the data files of the bundle `billing` of the server (a YAML data file shows as JSON), the query `x := data.billing.allow` and the input
  `{"amount": 5}`. Without a query, the query is `data`. A bundle that the server does not have gives 404. A name that
  is not a `BundleName` gives 400.
- The other requests go to the server.

The debugger uses the `Rego` of the server, with its `RegoCache`. The authentication filter of the server examines each
request to the debugger too. The debugger keeps no state, so it works with many instances of the server. The debugger
reads its Datastar client and its stylesheet from the classpath, so it works in any working directory.

## Why it is a separate module

The debugger brings kotlinx.html, `http4k-web-datastar` and `values4k`. A decision server that does not need a debugger
must not have them, because each dependency can bring a CVE alert. Thus `rego4k-server` does not depend on
`rego4k-debugger`, and the debugger does not depend on the server. This small module joins them. It uses only the
public API of the two modules: `DecisionServer.rego`, `DecisionServer.authentication`, `DecisionServer.bundle(name)`,
`Debugger.page` and `Signals.of`.

## Tests

`MountedDebuggerTest` runs the server with the debugger below `/debugger`. Gradle runs it in the directory of this
module, not in the directory of `rego4k-debugger`, so it also shows that the debugger works in an other working
directory. It tests the authentication, the redirect, the page and `datastar.js`, a page with a bundle of the server,
a replay of its query in `DatastarWebDriver`, and the errors for a bundle.

## Dependencies

- [`rego4k-server`](../server/README.md) (`api`).
- [`rego4k-debugger`](../debugger/README.md) (`api`), with kotlinx.html, `http4k-web-datastar` and `values4k`.
- For the tests only: [`rego4k-builtins-stdlib-pure`](../builtins/stdlib-pure/README.md) and
  `http4k-testing-webdriver-datastar`.
