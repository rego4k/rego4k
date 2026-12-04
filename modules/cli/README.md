# cli

The command line of rego4k: `rego4k`, one runnable jar. Each module of this group is the command line of one area of
rego4k, and gives its commands as a list of `Command`s. `cli/full` puts the commands of all the modules in one
command line, with OPA's builtins.

| Module | Artifact | For |
|---|---|---|
| [`core`](core/README.md) | `rego4k-cli-core` | `Command`, `Flags` and `Cli`: a command, its flags as OPA reads them, and the dispatch of a command line to its command. |
| [`opa`](opa/README.md) | `rego4k-cli-opa` | `opaCommands(rego)`: the commands of `opa` that rego4k shares with OPA (`eval`, `check`, `fmt`, `parse`, `test` and `build`), with OPA's flags, output and exit codes. |
| [`decision-signing`](decision-signing/README.md) | `rego4k-cli-decision-signing` | `decisionSigningCommands(rego)`: `sign-decision`, `verify-decision`, `reproduce-decision` and `sign-input`, and the flags of signing keys and trusts that other commands share. |
| [`shaking`](shaking/README.md) | `rego4k-cli-shaking` | `shakingCommands(rego)`: `shake`, the tree shaking of a bundle for its entrypoints, its dry run, and the build of its wasm modules by `opa build -t wasm`. |
| [`server`](server/README.md) | `rego4k-cli-server` | `serverCommands(rego)`: `run --server`, the decision server with the flags of `opa run --server` that it can honour, and flags of rego4k for its own modules. |
| [`full`](full/README.md) | `rego4k-cli-full` | `main`: the commands of all the modules, and the task that writes `rego4k.jar` and its start script (`just cli`). |

## Why the modules are separate

- Each area has its own dependencies. The commands of `opa` need the formatter and the test runner. The commands of
  signed decisions need the signer. The server command needs the decision server and http4k.
- An application can make its own command line from the modules that it needs, with its own builtins:
  `Cli(opaCommands(Rego(Builtins.stdlib.pure(regex) + myBuiltins)))`.
- `cli/full` is only the list of the commands of all the modules, and the jar. A new area adds a module, and adds its
  commands to the list in `cli/full`.
