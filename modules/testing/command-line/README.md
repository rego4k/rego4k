# rego4k-testing-command-line

`rego4k-testing-command-line` is `opa test` with rego4k: the command `rego4k-test`. It prints the text of `opa test`,
and gives its exit codes.

## Run it

```sh
just test-rego policies
just test-rego -v --run 'authz' policies
just test-rego -b bundles/http-api
```

`just test-rego` installs the start script with `./gradlew :testing-command-line:installDist`, and runs it in the
directory of the shell. Thus the paths are relative to that directory, and the locations in the text are the paths as
you give them, as in `opa test`.

```text
rego4k-test [-v] [-b] [--run <regex>] [-z] [--strict-builtin-errors] [--fail-on-empty] <path> [path...]
```

- The flags have the meanings of `opa test`. A flag can also have the form `--name=value`.
- With `-b` (`--bundle`), the path is one bundle: a directory or a `.tar.gz` file.
- The builtins are OPA's: `Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml`.
- The exit code is 0 if each test passed, 2 if a test did not pass, and 1 if a file did not load or a module did not
  compile.

The differences from `opa test` and the flags that are not supported are in the
[README of `rego4k-testing-core`](../core/README.md#differences-from-opa-test).

## Contents

- `main`: it reads the command line (`TestOptions`), and runs `TestCommand` with OPA's builtins.
- `TestCommand(rego).run(options, out, err)`: the command with another `Rego`, for example with your own builtins.

## Tests

`ComparisonWithOpaTest` runs each line of `commands.txt`: the name of a directory in `policies/` and the flags. It runs
`opa test` and `TestCommand` with the same arguments, and compares the exit codes, the errors and the text. The
directories hold 26 sets of policies: the outcomes, `print`, skipped tests, builtin errors, conflicts, functions,
duplicate names, ref heads, test cases, `with`, data files, files in directories, notes, `every` and `not`, imports,
partial rules, `else`, a parse error, a compile error, no tests, metadata, packages with quoted names, long paths and
bundles.

The comparison changes the times, the names of the vars of the compiler, the order of the tests, the tracebacks and the
lists of conflicting values. Its KDoc tells why. It needs the opa binary in `OPA_BIN` or in `.bench-tools/opa`.

## Dependencies

- [`rego4k-testing-core`](../core/README.md) (`api`).
- `rego4k-builtins-stdlib-pure`, `rego4k-builtins-stdlib-provided`, `rego4k-builtins-stdlib-impure` and
  `rego4k-builtins-yaml`.
