# server

The decision server: an http4k server that hosts the policies of bundles, as OPA's server does. The server is a group
of modules, so that an operator gets only the code and the dependencies of the parts that they use.

| Module | Artifact | What it holds |
|---|---|---|
| [`policies`](policies/README.md) | `rego4k-server-policies` | The base of the server: the bundles, OPA's REST API and the signed decisions. |
| [`signing`](signing/README.md) | `rego4k-server-signing` | The signed decisions. Now they are in `policies`. |
| [`debugger`](debugger/README.md) | `rego4k-server-debugger` | The policy debugger, alone or on the server below a path. |
| [`all`](all/README.md) | `rego4k-server-all` | The default server, with all the modules. |
