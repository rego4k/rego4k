# The command line

`rego4k` is a command line with the commands of `opa` that rego4k shares with [OPA](https://www.openpolicyagent.org), and the commands of rego4k.

- The **commands of `opa`** have OPA's flags, output and exit codes.
- The **commands of rego4k** are signed decisions, tree shaking and the decision server.

A **test** of [`rego4k-cli-opa`](/docs/modules/#rego4k-cli-opa) runs 244 command lines through `opa` and `rego4k`, and compares them. **234** give the same output and the same exit code. See [the command lines that differ](#the-command-lines-that-differ).

## Run it

`just cli` builds the **jar** and its **start script**, and prints the path of the script.
[just](https://github.com/casey/just) is a command runner, as `make` is. rego4k needs **Java 21** or later.

```sh
just cli
rego4k eval -d policies -i input.json -f pretty data.authz.allow
rego4k test -v policies
rego4k fmt -l policies
rego4k run --server -b bundle.tar.gz --with-debugger --with-shaking
rego4k shake -e authz/allow -o shaken.tar.gz bundle.tar.gz
rego4k sign-decision authz/allow -b bundle.tar.gz -i input.json --signing-key leaf.key --signing-algorithm ES256
```

| Command | Module | What it does |
|---|---|---|
| `eval`, `check`, `fmt`, `parse`, `test`, `build` | [`rego4k-cli-opa`](/docs/modules/#rego4k-cli-opa) | The commands of `opa`, with OPA's flags. A flag of OPA that rego4k does not support is an error. |
| `sign-decision`, `verify-decision`, `reproduce-decision`, `sign-input` | [`rego4k-cli-decision-signing`](/docs/modules/#rego4k-cli-decision-signing) | Signed decisions and signed inputs. |
| `shake` | [`rego4k-cli-shaking`](/docs/modules/#rego4k-cli-shaking) | Tree shaking of a bundle for its entrypoints, its dry run, and with `--wasm`, new wasm modules. |
| `run --server` | [`rego4k-cli-server`](/docs/modules/#rego4k-cli-server) | The decision server, with the flags of `opa run --server` that it can honour. |

The README of each module lists its **flags**. [Divergences from OPA](/divergences/) lists the **differences of the
output**.

## The command lines that differ

10 of the 244 command lines of the test give another result than `opa`:

| Command line | What rego4k does |
|---|---|
| `version` | It is an unknown command. |
| `check --strict` | The flag is an error. |
| `build -O 1` | The flag is an error. To make a bundle smaller, use [tree shaking](/docs/bundles/#tree-shaking). |
| `test --format=json` | The flag is an error. |
| `eval --partial` with `-f pretty` or `-f source` (2 lines) | The format is an error. rego4k writes the result of a partial evaluation only as JSON. |
| `eval --partial --explain full` | The flag is an error. A partial evaluation has no trace. |
| `eval --partial` (2 lines) | The result means the same, but the vars that the evaluator makes have other names. |
| `eval --explain debug` | The trace leaves out the unification of two plain values, for example `Unify "alice" = "alice"`. |

## Limit each evaluation of the server

`rego4k run --server` has two flags that give each evaluation a **budget** (see
[the budget of an evaluation](/docs/queries/#the-budget-of-an-evaluation)):

- `--budget-time <duration>` limits the **time** of each evaluation, for example `2s` or `500ms`.
- `--budget-steps <steps>` limits the number of **steps** of each evaluation, for example `100000`.

```sh
rego4k run --server -b bundle.tar.gz --budget-time 2s --budget-steps 100000
```

If an evaluation uses more, it stops with the error `eval_cancel_error`, and the server gives 500. Without the flags,
an evaluation has no limit, as in OPA. If the policies or the inputs come from people that you do not trust, give both
flags.

## Your own command line

`Cli` runs the command that a command line names, and each module gives its **commands as a list**. An application can
make a command line with its **own builtins**, or with **only some commands**:

```kotlin docs-cli-own
```

`Cli.run` gives the **exit code** of the command. An **error** of the command line prints `Error: <message>` and the
usage of the command, with the exit code 1, as `opa` does.
