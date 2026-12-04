# verification/opa-latest

The checks of rego4k against the latest release of OPA. The build uses the pinned version of OPA (`opaVersion` in
`gradle.properties`). A new release of OPA can add conformance cases, change a builtin or add a builtin. The workflow
[`opa-latest`](../../.github/workflows/opa-latest.yml) runs the checks each day, if the latest release is not the
pinned version. This directory holds the script of its report, and the files that the report reads and writes. It is
not a Gradle module.

## The files

| File | What it holds |
|---|---|
| `report.py` | The script that finds the differences, writes the record and the page, and fails for a difference that is not documented. Run it with `python3 -I`. |
| `tested-versions.tsv` | The record of each tested release: one line for each version, with the pinned version of the run (the baseline), the outcome of each check and the numbers of differences. The date is the date of the last run that gave different results, so a run with the same results does not commit. The workflow writes it. |
| `documented-differences.tsv` | The differences that stay: one line `<key><tab><reason>` for each difference. A person or an agent writes it. |
| [`site/content/pages/opa-latest.md`](../../site/content/pages/opa-latest.md) | The page of the differences of the newest tested release, with the key, the detail and the command of each difference. The workflow writes it, and the site shows it at https://rego4k.dev/opa-latest/. |

## The differences

A difference is a result of a check that the latest release gives and the pinned version does not give. Each
difference has a key that stays the same from run to run. These are the kinds of keys:

| Key | The difference |
|---|---|
| `builtin:<name>` | `opa capabilities` of the release has a builtin that the pinned version does not have. rego4k has the builtins of the pinned version. |
| `conformance:<file>#<note>` | A case of the conformance suite of the release fails. All the cases of the pinned version pass. |
| `test:<class>#<test>` | Another test fails with the opa binary of the release, for example `OpaContractTest` or `BuiltinDescriptionsTest`. |
| `fuzz-gate:<case>` | The fuzz gate finds a new difference, a known difference with a different outcome, or a known difference that is gone. |
| `step:<step>` | The step `tests`, `fuzz-gate` or `fuzz` fails, but no test, case or difference of the fuzz gate explains it. |

The fuzz run (`fuzzNightly`) uses the date as its seed. Thus its differences have no stable key, and they do not fail
the workflow. The job log gives their number.

## The fail rule

The script fails, and so the workflow fails, in these conditions:
- A difference occurs, and its key is not in `documented-differences.tsv`.
- A key of `documented-differences.tsv` does not occur. Then the list stays correct, as the fuzz gate does for a known
  difference that is gone.

Thus the workflow fails each day until each difference is fixed or documented. To fix the differences, give the page
to a coding agent: for each difference, the page gives the command that shows it. If the latest release is the pinned
version, the workflow does not run the checks, writes nothing and passes.

## Run the report locally

1. Download the opa binary of the release into a directory of your own, and examine its checksum. The page gives the commands.
2. Set `OPA_BIN` to the binary.
3. Run `./gradlew test --continue -PopaVersion=<tag>`.
4. Run `mkdir -p build/opa-latest && ./gradlew fuzzGate -PopaVersion=<tag> > build/opa-latest/fuzz-gate.txt`.
5. Run `python3 -I verification/opa-latest/report.py <tag> <tests> <fuzz-gate> <fuzz>`, with the outcome `success` or
   `failure` of each check.

The script reads the conformance report and the JUnit results in the `build` directories of the modules. In the
devcontainer, these directories are in the Gradle home (see `settings.gradle.kts`), so run the steps outside the
devcontainer, or copy the files. Do not commit the record and the page of a local run.
