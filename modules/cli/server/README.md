# rego4k-cli-server

`rego4k-cli-server` is the command `rego4k run --server`, which serves policies with OPA's REST API, as
`opa run --server` does. `serverCommands(rego)` gives the command
`run --server`, and [`rego4k-cli-full`](../full/README.md) puts it in the command `rego4k`. The command serves the
policies of its paths with the modules of [`modules/server`](../../server/README.md), as `opa run --server` serves
them with OPA. A script or a container that starts `opa run --server` can start `rego4k run --server` with the same
flags and the same paths.

## Run it

```sh
just cli
rego4k run --server policies/                                    # policy files and data files, as OPA's loader reads them
rego4k run --server --addr :8181 -b bundle.tar.gz                # a bundle, on all the interfaces
rego4k run -s -b bundle/ billing=billing.tar.gz --with-debugger   # a default bundle, and a bundle with the name billing
rego4k run -s -b bundle/ --signing-key leaf.key --signing-algorithm ES256 --signing-chain chain.pem \
  --upstream-key billing=billing.pub --upstream-algorithm ES256  # signed decisions, which need a signed input
rego4k run -s policies/ --budget-time 2s --budget-steps 100000   # each evaluation stops after 2 s or 100000 steps
```

The command prints the address, and runs until the process stops. `just server <bundle> [<port>]` builds the jar, and
runs the command on the bundle with `--watch`, the docs, the debugger and tree shaking.

## The flags of OPA

The command has these flags of `opa run`:

| Flag | What it does |
|---|---|
| `-s`, `--server` | The server mode. rego4k has no REPL, so `rego4k run` without `--server` is an error. |
| `-a`, `--addr` | The address: `<host>:<port>`, or `:<port>` for all the interfaces. The default is OPA's `localhost:8181`. The flag can occur one time. A UNIX domain socket (`unix://`) is an error. |
| `-b`, `--bundle` | The paths are bundles: directories or `.tar.gz` files. |
| `-w`, `--watch` | The server reads the paths again each second. If the new policy compiles, the server serves it. If not, it keeps the old policy and prints the error. |
| `--skip-version-check` | It has no effect: rego4k does not ask for its latest version. Scripts for OPA often give it. |

The other flags of `opa run` are errors, with the message `Error: not supported by rego4k: --<flag>` and the exit
code 1. Thus a script that needs a capability that rego4k does not have stops. The server of rego4k does not support
TLS, logs, a configuration file, authentication or the verification of signed bundles. Thus the command rejects these
flags: `--tls-cert-file`, `--tls-private-key-file`, `--tls-ca-cert-file`, `--tls-cert-refresh-period`,
`--tls-cipher-suites`, `--min-tls-version`, `-l` (`--log-level`), `--log-format`, `--log-level-request`,
`--log-timestamp-format`, `-c` (`--config-file`), `--set`, `--set-file`, `--watch-config`, `--authentication`,
`--authorization`, `--verification-key`, `--verification-key-id`, `--signing-alg`, `--scope`, `--skip-verify`,
`--exclude-files-verify`, and the other flags of `opa run --help`.

## The paths

- Without `-b`, the paths are policy files and directories, as `opa run` and `opa eval -d` read them (`PolicySources`
  of [`rego4k-cli-opa`](../opa/README.md)). They make the default bundle.
- With `-b`, each path is a bundle, read with `Bundle.read`. A path with no name is the default bundle, at OPA's paths,
  for example `/v1/data`. A path `<name>=<path>` is a bundle with the name, at `/bundles/<name>/v1/data`. OPA puts the
  documents of all its bundles in one tree. rego4k serves each bundle on its own, so two paths with no name are an error.
- Without paths, the default bundle is empty.

The names of the files of a bundle are the names in the bundle. Thus the hash of the policy of a signed decision is
the hash of the bundle, and `rego4k reproduce-decision -b <bundle>` can reproduce the decision.

## The flags of rego4k

These flags add rego4k's own modules. Without them, the server has only OPA's REST API (`OpaApi`), as `opa run --server`.

| Flag | The module |
|---|---|
| `--with-docs` | The page of the OpenAPI descriptions at `/openapi` (`ApiDocs`). |
| `--with-debugger` | The debugger below `/debugger` (`DebuggerModule`). |
| `--with-shaking` | The dry run of tree shaking at `/v1/shaking`, and its page below `/shaking` (`TreeShaking`). |
| `--signing-key`, `--signing-algorithm`, `--signing-chain`, `--signing-key-id` | The signed decisions at `/v1/signed/data` (`SignedDecisions`). The flags are the flags of a signing key of [`rego4k-cli-decision-signing`](../decision-signing/README.md#the-flags-of-keys-and-trusts). |
| `--upstream-key`, `--upstream-authority`, `--upstream-algorithm` | The trust of the upstreams whose signed inputs the signed decisions accept (`SignedInputs`). |
| `--signed-input` | `required`, `optional` or `ignored`. With an upstream trust, the default is `required`. Without one, the default is `ignored`, and the other values are errors. |
| `--allow-input-in-attestations` | A signed decision can include the input (`Inclusions`). The caller sent the input, so it learns nothing new. |
| `--dangerously-allow-policy-in-attestations` | A signed decision can include the policy source: the `.rego` files and the `.manifest`. See the danger below. |
| `--dangerously-allow-data-in-attestations` | A signed decision can include the data that the query got. See the danger below. |
| `--include-in-attestations <items>` | The values of a request with no query parameter `include`, for example `input`. Each item needs its flag above. |
| `--dangerously-allow-unsafe-queries` | A query of a client can call `http.send` on the Query API and the Compile API (`UnsafeBuiltins.DANGEROUSLY_ALLOW_ALL`). See the danger below. |

A request selects the values of a signed decision with the query parameter `include`, for example
`?include=input,policy`. The server refuses an item that its flags do not allow (400). The flags of the values need
`--signing-key`. By default, a signed decision has only the SHA-256 of each item.

**The danger of `--dangerously-allow-policy-in-attestations`.** Each caller of the route, and each system that later reads a decision, sees the whole policy: its rules, its
exceptions, and each name, limit or address in the Rego. Use it only if the policy has nothing confidential, for
example an open-source policy or a demo.

**The danger of `--dangerously-allow-data-in-attestations`.** Each caller of the route, and each system that later reads a decision, sees all of the data: for example the lists
of users, the limits, and the keys or tokens in the data files. A caller can ask for a decision only to read the data.
Use it only if each caller may see all of the data, or if the data holds nothing secret.

**The danger of `--dangerously-allow-unsafe-queries`.** By default the server refuses a query of the Query API or the
Compile API that uses `http.send`, as OPA does (GHSA-f524-rf33-2jjr). With this flag, any caller of these APIs can make
the server send an HTTP request to any host that the server can reach, and read the response: an internal service, a
cloud metadata endpoint or another host behind the firewall (SSRF). Use it only when every caller is already trusted.
Pair it with a filter on the `http.send` `HttpHandler` that allows only the hosts that a query may reach.

`rego4k run --help` also shows the danger of each of these three flags.

These flags limit each evaluation of each module, as the `Budget` of [`rego4k-core`](../../core/README.md) does:

| Flag | The limit |
|---|---|
| `--budget-time <duration>` | The time of each evaluation, in the format of Kotlin's `Duration`, for example `2s`, `500ms` or `1m 30s`. |
| `--budget-steps <steps>` | The steps of each evaluation, for example `100000`. The evaluator spends one step for each body, each item of an iteration and each call. |

If an evaluation uses more, it stops with the error `eval_cancel_error`, and the server gives 500. Without the flags,
an evaluation has no limit, as in OPA. A server that evaluates the policies of other people needs both limits, because a
time alone does not limit the memory. Each limit is optional, so each limit has its own flag with one value, as each flag
of OPA has.

The flags of rego4k have names that OPA's flags do not have. `--signing-key` of rego4k signs decisions. OPA's
`--signing-alg` of `opa run` is for the verification of bundles, and rego4k rejects it.

The server authenticates nobody. Each signed decision names the principal
`{"issuer": "rego4k", "subject": "unauthenticated"}`. In production, write a `main` that gives `DecisionServer` the
authentication filter of the application (see [`modules/server`](../../server/README.md)).

## Why the module is separate

The command needs the decision server, http4k and the debugger. `rego4k-cli-opa` must stay small, for an application
that needs only the commands of `opa`. Thus the server command is in its own module, which depends on the modules of
the decision server.

This command is the only command line of the decision server. A module is off unless its flag turns it on, so the
command needs no flag that turns a module off. OPA's REST API is always on, because the command replaces
`opa run --server`. `--watch` reads the bundles again each second.

## Tests

- `RunCommandTest` starts the command on a free port, and sends requests over HTTP: a decision, a signed decision with
  a signed input, the debugger page, the tree shaking route and page, and the page of the docs. It also serves policy
  files, a bundle with a name, and a policy after a change with `--watch`. It checks the errors of the command line.
- `ComparisonWithOpaTest` starts `opa run --server` and `rego4k run --server` with the same flags, on a bundle and on
  policy files, and sends the same requests of the Data API to both. A response with the status 200 must have the same
  JSON. An error must have the same status and the same `code`. The test needs the opa binary in `OPA_BIN` or in
  `.bench-tools/opa`. Without it, the test does not run.

## Dependencies

- [`rego4k-cli-core`](../core/README.md) (`api`): `Command` and `Flags`.
- [`rego4k-server-core`](../../server/core/README.md) (`api`): `DecisionServer` and `HostedBundles`.
- [`rego4k-server-policies`](../../server/policies/README.md), [`rego4k-server-signing`](../../server/signing/README.md),
  [`rego4k-server-debugger`](../../server/debugger/README.md), [`rego4k-server-shaking`](../../server/shaking/README.md)
  and [`rego4k-server-docs`](../../server/docs/README.md): the modules of the decision server.
- [`rego4k-cli-opa`](../opa/README.md): `PolicySources`, the policy files of the paths, as OPA's loader reads them.
- [`rego4k-cli-decision-signing`](../decision-signing/README.md): `SigningKeyFlags` and `TrustFlags`.
- The JDK's HTTP server (`com.sun.net.httpserver`), with http4k's `HttpExchangeHandler`. It listens on the host of
  `--addr`. http4k's `SunHttp` listens on all the interfaces.
- For the tests only: OPA's builtins.
