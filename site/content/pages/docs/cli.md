# The command line

If you already use `opa` on the command line, you'll feel at home with `rego4k`. It has many of the same commands as
[OPA](https://www.openpolicyagent.org), with the same flags, output and exit codes. It also has commands of its own, for
signed decisions, tree shaking and the decision server.

To make sure that it really does behave like `opa`, we run 244 command lines through both, and compare them. **234**
give the same output and the same exit code. The other 10 are in [the command lines that
differ](#the-command-lines-that-differ).

## Run it

`just cli` builds the **jar** and its **start script**, and prints the path of the script. You'll need **Java 21** or
later, and [just](https://github.com/casey/just), a command runner like `make`.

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

The README of each module lists its **flags**.

## The command lines that differ

These are the 10 command lines of the test that don't give the same result as `opa`:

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

For differences in the results themselves, see [Divergences from OPA](/divergences/).

## Limit each evaluation of the server

By default, an evaluation can take as long as it likes, as in OPA. If your policies or inputs come from people you don't
trust, one of them could keep your server busy for a very long time. You can stop this by giving each evaluation a
[budget](/docs/queries/#the-budget-of-an-evaluation):

```sh
rego4k run --server -b bundle.tar.gz --budget-time 2s --budget-steps 100000
```

- `--budget-time <duration>` limits the **time** of each evaluation, for example `2s` or `500ms`.
- `--budget-steps <steps>` limits the number of **steps** of each evaluation, for example `100000`.

An evaluation that uses more stops with the error `eval_cancel_error`, and the server gives 500. It's best to use both
flags, because a limit on the time alone doesn't limit the memory.

## Unsafe builtins on the Query and Compile APIs

A client that calls the **Query API** or the **Compile API** sends its own query, not one from your bundle. So the
server **refuses** a query that calls `http.send`, as OPA does. Without this, any caller could make the server fetch a
URL and read the response: a request to an internal service, a cloud metadata endpoint or another host behind your
firewall (SSRF).

If every caller is already trusted, `--dangerously-allow-unsafe-queries` turns the restriction off, and a client query
can then call `http.send`. Turn it on only when you trust every caller, and pair it with a **filter** on the
`http.send` `HttpHandler` that allows only the hosts a query may reach. See
[the server docs](/docs/server/#unsafe-builtins-on-the-query-and-compile-apis).

## Your own command line

You can also build a command line of your own, with **your own builtins**, or with **only some of the commands**. Each
module gives its **commands as a list**, and `Cli` runs the one that the user asks for:

```kotlin docs-cli-own
```

`Cli.run` returns the **exit code** of the command. If the user gets something wrong, they'll see `Error: <message>` and
the usage of the command, with the exit code 1, as in `opa`.
