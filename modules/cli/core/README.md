# rego4k-cli-core

`rego4k-cli-core` is the base of rego4k's command line: it reads the flags of a command as `opa` reads them, and runs
the command. Each module in `modules/cli` gives its commands as `Command`s,
and `Cli` runs the command that a command line names.

## Contents

- `Command`: a command with a name, its arguments in the usage, its `Flags`, and `run`, which gives the exit code.
- `Cli(commands)`: it finds the command of the first argument, reads its flags, and runs it. An error of the command
  line prints `Error: <message>` and the usage of the command, with the exit code 1, as `opa` does.
- `Console`: the output, the errors and the input stream of a command. `Console.standard()` gives the streams of the
  process in UTF-8.
- `flags/`: `Flag` and `Flags`. `Flags.parse` reads a command line as OPA's library pflag reads it, with pflag's forms
  (`--format json`, `--format=json`, `-f json`, `-fjson`, `-f=json`, `-vb`) and pflag's messages. A flag of OPA that
  rego4k does not support is an error: `not supported by rego4k: --<flag>`.

## Dependencies

- No dependencies, not even `rego4k-core`. A command gets its engine from its module.
