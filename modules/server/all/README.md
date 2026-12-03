# rego4k-server-all

`rego4k-server-all` is the default decision server. It depends on all the modules of [`modules/server`](../README.md),
and its `main` runs them all in one server. An application that needs all the modules depends on this module.

## Run it

```sh
rego4k-server [--without=<module>]... [--key=<private key PEM> --chain=<certificate chain PEM> --algorithm=<algorithm>] <bundle> <port> [<name>=<bundle> ...]
./gradlew :server-all:run --args="--key=/path/leaf.key --chain=/path/chain.pem --algorithm=ES256 /path/bundle.tar.gz 8181"
```

Gradle runs `main` in the directory of the module, so give absolute paths.

- The modules are `docs` (an HTML page of the OpenAPI descriptions at `/openapi`), `policies` (OPA's REST API),
  `signing` (the signed decisions), `debugger` (the debugger below `/debugger`) and `shaking` (the dry run of tree
  shaking at `/v1/shaking`, and its page below `/shaking`). `--without=<module>` turns a module
  off. The option can occur more than one time.
- The module `signing` needs `--key`, `--chain` and `--algorithm`. Without them, give `--without=signing`.
- A bundle is a directory or a `.tar.gz` file. The first bundle is the default bundle. Each `<name>=<bundle>` adds a
  bundle with the name.
- The server reads each bundle again each 30 s. A bundle that fails keeps its policy.
- The server has OPA's builtins: `Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml`.
- One `Rego` with a `RegoCache` compiles all the bundles.
- It authenticates nobody. Each signed decision names the principal `{"issuer": "rego4k-server", "subject": "unauthenticated"}`.
  In production, write a `main` that gives `DecisionServer` the authentication filter of the application.

```sh
curl -X POST localhost:8181/v1/signed/data/authz/allow -d '{"input": {"user": "alice"}}'
```

## Tests

`ServerTest` runs the server with all the modules, and with a module turned off. It also reads valid and invalid
command lines.

## Dependencies

- [`rego4k-server-policies`](../policies/README.md), [`rego4k-server-signing`](../signing/README.md),
  [`rego4k-server-debugger`](../debugger/README.md), [`rego4k-server-shaking`](../shaking/README.md) and
  [`rego4k-server-docs`](../docs/README.md) (`api`).
- `rego4k-builtins-stdlib-pure`, `rego4k-builtins-stdlib-provided`, `rego4k-builtins-stdlib-impure` and
  `rego4k-builtins-yaml`, for the builtins of `main`.
