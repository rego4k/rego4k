# rego4k-cli-opa

`rego4k-cli-opa` is the command line of `opa`, with rego4k in place of OPA. `opaCommands(rego)` gives the commands that
rego4k shares with OPA, and [`rego4k-cli-full`](../full/README.md) puts them in the command `rego4k`. The commands
are `eval`, `check`, `fmt`, `parse`, `test` and `build`. Each command has OPA's flags, and gives OPA's output and OPA's
exit codes. A command calls rego4k in the process. `check`, `fmt`, `parse` and `build` call the
capabilities of [`rego4k-opa-embedded`](../../opa/embedded/README.md). `eval` calls `Rego` itself, because `opa eval`
prints the value, the text and the location of each expression, and the capability `Evaluation` gives only the bindings.

## Why it exists

- It proves that rego4k matches OPA's capabilities, with no gaps. The same command lines, with the same files, run
  through `opa` and through `rego4k`, and a test compares the output and the exit codes. A capability that rego4k does
  not have shows as a failed command, not as a gap that nobody saw. The first runs of the test found differences in the
  AST JSON of `opa parse` and in the data file of `opa build`, and rego4k now gives OPA's output.
- It is a replacement for `opa` where a JVM is already present. Scripts, CI steps, pre-commit hooks and editor plugins
  that call `opa fmt` or `opa check` work with no change.
- It needs no Go binary for each platform. One jar runs on each platform that has a JVM.
- It gives users a quick way to try rego4k on their own policies, before they write any Kotlin.

## Run it

```sh
just cli
rego4k eval -d policies -i input.json -f pretty data.authz.allow
rego4k fmt -l policies
```

See [`rego4k-cli-full`](../full/README.md) for the jar and its start script. An application can give its own builtins:
`Cli(opaCommands(Rego(Builtins.Pure.stdlib(regex) + myBuiltins))).run(args, Console.standard())` runs a command with them.

## The commands and the flags

| Command | The flags that rego4k supports |
|---|---|
| `eval <query>` | `-d`, `-b`, `-i`, `-I` (`--stdin-input`), `--stdin`, `-f` (`json`, `values`, `bindings`, `pretty`, `raw`, `discard`), `--strict-builtin-errors`, `--explain` (`off`, `full`, `notes`, `fails`, `debug`), `--fail`, `--fail-defined`, `-p` (`--partial`), `-u` (`--unknowns`), `--disable-inlining`, `--shallow-inlining`, `--nondeterminstic-builtins` |
| `check <path>...` | `-b`, `-f` (`pretty`, `json`) |
| `fmt [path...]` | `-w`, `-l`, `-d` (`--diff`), `--fail` |
| `parse <path>` | `-f` (`pretty`, `json`), `--json-include` (`locations`, `comments`, and `-` before an option to exclude it) |
| `test <path>...` | `-v`, `-b`, `-r` (`--run`), `-p` (`--parallel`), `--debug` (rego4k extension: opens the time-travelling debugger with all failing tests after the suite finishes), `-z`, `--strict-builtin-errors`, `--fail-on-empty` |
| `build <path>...` | `-b`, `-o`, `-r` (`--revision`) |

A flag has the forms of OPA's flags: `--format json`, `--format=json`, `-f json`, `-fjson` and `-f=json`. A bool flag
can have a value, for example `--fail=false`. Each command also has `-h` (`--help`).

The other flags of these commands are flags of OPA that rego4k does not support. Each one is an error, with the
message `Error: not supported by rego4k: --<flag>` and the exit code 1. Thus a script that needs a capability that
rego4k does not have stops, and does not get another result. The flags are:
- `eval`: `--capabilities`, `--compatible`, `--count`, `--coverage`, `--coverage-runs`, `--disable-early-exit`,
  `--disable-indexing`, `-e`, `--ignore`, `--import`, `--instrument`, `--metrics`, `-O`,
  `--optimize-store-for-read-speed`, `--package`, `--pretty-limit`, `--profile`, `--profile-limit`, `--profile-sort`,
  `-s`, `--show-builtin-errors`, `-S` (`--strict`), `-t`, `--timeout`, `--v0-compatible` and `--var-values`.
  `--explain` with `--format json` or `--format discard` is also an error, because rego4k cannot give the JSON of the
  events of a trace. With `--partial`, `--explain` is an error, because the partial evaluator has no trace. With
  `--partial`, `--format pretty` and `--format source` are errors too, because rego4k cannot write the residual
  queries and the support modules as Rego text. `--format json` gives OPA's JSON of them.
- `check`: `--capabilities`, `--compatible`, `--ignore`, `-m`, `-s`, `-S` (`--strict`), `--v0-compatible` and `--v0-v1`.
  rego4k's compiler has no strict mode.
- `fmt`: `--capabilities`, `--check-result`, `--compatible`, `--drop-v0-imports`, `--v0-compatible` and `--v0-v1`.
- `parse`: `--compatible` and `--v0-compatible`.
- `test`: `--bench`, `--benchmem`, `--capabilities`, `--compatible`, `--count`, `-c` (`--coverage`), `--coverage-runs`,
  `--explain`, `-f` (`--format`), `--ignore`, `-m`, `-s`, `--sort`, `-t`, `--threshold`, `--timeout`,
  `--v0-compatible`, `--var-values` and `-w`. `-b` with more than one path is also an error: rego4k reads one bundle.
- `build`: each flag of `opa build` except `-b`, `-o` and `-r`. `-O` is OPA's optimization by partial evaluation. It is
  not the tree shaking of rego4k (`rego4k shake`), so `rego4k build` rejects it. `-t wasm` and `-t plan` need a compiler
  that rego4k does not have, and the signing flags need `rego4k-bundles-signing`.

`run --server` is a command of [`rego4k-cli-server`](../server/README.md). The other commands of `opa`, for example `bench`,
are unknown commands, with the exit code 1.

## The comparison with opa

`ComparisonWithOpaTest` runs each line of `commands.txt` with `opa` and with the commands in a new JVM (`OpaCli.kt`),
each in its own copy of `files/`, and compares the exit codes, the output, the errors and the files that the command wrote. It reads a bundle
that `build` wrote as its files. It needs the opa binary in `OPA_BIN` or in `.bench-tools/opa`. The 244 lines run in
about 15 s, with 4 commands at a time.

The lines cover each command with its main flags, each output format of `eval`, the exit codes, the errors of a parse,
a compile, a type check, a builtin, a conflict and a missing file, the errors of the command line, and the locations
and the comments of `parse --json-include`. 234 lines give the same output. The other 10 lines are known differences.
The test checks that they still differ:
- `eval --explain debug`: rego4k's trace has no event for a unification of two scalars, for example
  `Unify "alice" = "alice"`.
- `eval --partial` (2 lines): the evaluators number the vars that they make in other ways.
- `eval --partial` with `-f pretty`, `-f source` or `--explain full`: rego4k writes the residual queries only as JSON, and
  its partial evaluator has no trace.
- `version`, `check --strict`, `build -O 1` and `test --format=json`: rego4k does not have these capabilities, and gives
  an error with the exit code 1.

The comparison changes some parts of OPA's text that rego4k does not give. Its KDoc tells why:
- After an error of the command line, OPA prints its whole help. rego4k prints a short usage. The comparison keeps only
  the first line, `Error: ...`.
- rego4k does not record the stack of an error of an evaluation, so the comparison removes `stack_trace` from OPA's
  JSON and `Traceback:` from OPA's text.
- OPA's JSON of a type error has the types in `details`. rego4k gives them only as text.
- rego4k writes the keys of a `.manifest` in the order of their bytes. OPA writes them in the order of the fields of
  its struct, for example `revision` before `roots`.
- `opa test` runs the tests in parallel, and prints times. The comparison sorts the tests and removes the times
  (`TestText`).

## Contents

- `opaCommands(rego)`: the commands, with the engine `rego`.
- `sources/`: `PolicySources`, the policy files and bundles of `-d`, `-b` and the paths, as OPA's loader reads them.
- `outputs/`: OPA's errors in text and in JSON (`OutputError`), and JSON objects in the order of their members (`JsonStruct`).
- `eval/`, `check/`, `fmt/`, `parse/`, `test/` and `builds/`: one package for each command. The package of `opa build`
  is `builds`, because git ignores each directory with the name `build`.

`rego4k test` is the one implementation of `opa test` as a command. It replaces `rego4k-test` of the module
`rego4k-testing-command-line`, which no longer exists.

## Dependencies

- [`rego4k-cli-core`](../core/README.md) (`api`): `Command` and `Flags`.
- [`rego4k-opa-embedded`](../../opa/embedded/README.md) (`api`): the capabilities, with rego4k in the process.
- [`rego4k-testing-core`](../../testing/core/README.md): the runner of `opa test`.
- For the tests only: OPA's builtins.
- `org.bitbucket.cowwoc:diff-match-patch`: the Java port of diff-match-patch. OPA's library go-diff is the Go port of
  the same algorithm, so `fmt -d` gives OPA's difference.
