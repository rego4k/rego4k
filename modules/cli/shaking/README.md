# rego4k-cli-shaking

`rego4k-cli-shaking` is the command `rego4k shake`, which makes a bundle with only the rules and the data that an
entrypoint can reach. `shakingCommands(rego)` gives the command `shake`, and
[`rego4k-cli-full`](../full/README.md) puts it in the command `rego4k`. The command calls `Bundle.shake` and
`Bundle.shakeDryRun` of [`rego4k-bundles-core`](../../bundles/core/README.md). With `--wasm`, it gives the shaken
bundle to `opa build -t wasm`, through `Opa.cli` of [`rego4k-opa-command-line`](../../opa/command-line/README.md).

## The command

```sh
rego4k shake -e authz/allow -o shaken.tar.gz bundle/
rego4k shake -e authz/allow --wasm --opa /usr/local/bin/opa -o wasm.tar.gz bundle.tar.gz
rego4k shake -e authz/allow --dry-run bundle/
rego4k shake -e authz/allow --dry-run -f json bundle/
```

`shake <bundle>` reads the bundle, a directory or a `.tar.gz` file, with `Bundle.read`. It keeps only the rules and
the data that the entrypoints can reach, and writes the shaken bundle. The names of the files are the names in the
bundle, so the shaken bundle has the same layout as the bundle.

| Flag | What it does |
|---|---|
| `-e`, `--entrypoint` | An entrypoint, in the form of `opa build -e`: `authz/allow` is `data.authz.allow`. Give at least one. The flag can occur more than one time. |
| `-o`, `--output` | The file of the shaken bundle. The default is `shaken.tar.gz`. |
| `--wasm` | Gives the shaken bundle to `opa build -t wasm -e <entrypoint>...`, and writes the shaken bundle with the wasm modules and the `wasm` entries of the manifest that OPA built (`WasmModules.rebuiltBy`). |
| `--opa` | The path of the `opa` binary for `--wasm`. The default finds `opa` on the `PATH`. |
| `--dry-run` | Writes no bundle. It prints the dry run: the kept, deleted and added lines of each file, the counts, and the builtins that the shaken bundle needs. |
| `-f`, `--format` | The format of the dry run: `pretty` (the default) or `json`. |

Without `--wasm`, the shaken bundle has no wasm modules, as with `WasmModules.DROP`. A wasm module holds all the Rego
of the bundle, and rego4k cannot compile Rego to WebAssembly. If the bundle had wasm modules, give `--wasm`, so that
OPA builds new ones from the shaken Rego.

If an entrypoint has no rules and no data, if a file cannot be read, or if `opa` cannot build the bundle, the command
prints `error: <reason>` and gives the exit code 1. An error of the command line prints `Error: <message>` and the usage.

## The dry run

The text has a line for each file, with its path and its counts. The lines of the file follow it: a kept line starts
with two spaces, a deleted line with `- `, and an added line with `+ `. The last two lines have the counts and the
builtins:

```text
authz/policy.rego: 5 kept, 2 deleted, 0 added
  package authz

  import data.lib.roles

  allow if roles.is_admin(input.user)
-
- unused := 1
lib/time.rego: removed, 3 deleted
- package lib.time
-
- now := time.now_ns()
...
8 lines kept, 8 deleted, 3 added. 3 files kept, 1 removed.
builtins: internal.member_2
```

The JSON has the members of the dry run of the server (`GET /v1/shaking` of
[`rego4k-server-shaking`](../../server/shaking/README.md)), without the name of the bundle: `entrypoints`, `builtins`,
`counts`, `removedFiles` and `files`.

## Why tree shaking has its own command

`rego4k build` has the flags of `opa build`, and `opa build` has no tree shaking. Its `-O` is an optimization by
partial evaluation, which is a different thing. A flag `--shake` on `build` would be a flag that OPA does not know.
Thus tree shaking is a command of its own, with its own name. The command also has the dry run, which builds nothing.

## Tests

`ShakeCommandTest` shakes a bundle with an unreachable rule, an unreachable module and data that the entrypoint reads
in part. It checks the shaken bundle, the dry run as text and as JSON, the errors, and the errors of the command line.
With the opa binary in `OPA_BIN` or in `.bench-tools/opa`, it also builds the wasm module of the shaken bundle. Without
the binary, that test does not run.

## Dependencies

- [`rego4k-cli-core`](../core/README.md) (`api`): `Command` and `Flags`.
- [`rego4k-bundles-core`](../../bundles/core/README.md) (`api`): `Bundle.shake` and `Bundle.shakeDryRun`.
- [`rego4k-opa-command-line`](../../opa/command-line/README.md): `Opa.cli`, for `--wasm`.
- For the tests only: the standard builtins.
