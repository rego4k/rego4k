# reports

The reports of the long runs of the fuzzer and of the mutation tests, the newest first. A report has a summary, what did
not run or failed, a table of the targets, the 30 findings that came most often with their smallest reproductions, and
the scores of PIT. The directory of a run has all the findings and the logs. They are not here, so that each file stays
small. See [`verification/fuzz`](../fuzz/README.md) for the targets and the findings.

| date | run | commit | time | result | findings in |
| --- | --- | --- | --- | --- | --- |

## Add a report

`./gradlew recordReport -Prun=<directory of the run> -Ptitle="<title>"` writes the report of the run to this directory and
adds its row to the table. A report with the same title and day replaces the earlier one.
- A soak run: `./gradlew recordReport -Prun=verification/soak/state -Ptitle="Soak run"`. Commit the report.
- The nightly run of GitHub Actions adds its report with `-PonlyNews`: only if the set of the targets with findings is not
  the same as in the last nightly report. Thus `main` does not get a commit each night.

The report of a soak run of an earlier version (before the targets, for example the run in the worktree `soak48`) has other
names of columns. Copy its state directory, and change the copy with these steps. Do not change the original.
1. Run `cp -r <state> /tmp/soak-import`.
2. Run `sed -i '1s/\tmode\t/\ttarget\t/; 1s/\tdifferences\t/\tbroken\t/' /tmp/soak-import/rounds.tsv`.
3. Run `awk -F'\t' -v OFS='\t' 'NR == 1 { $3 = "target"; $6 = "index" } NR > 1 { $3 = ($3 == "opa run --server" ? "opa/programs" : "opa/programs-in-opa-eval"); split($5, a, /[-\/]/); $6 = a[2] } 1' /tmp/soak-import/findings.tsv > /tmp/f && mv /tmp/f /tmp/soak-import/findings.tsv`.
4. Write `/tmp/soak-import/facts.properties` with `commit`, `opa`, `jdk`, `machine` and `start` (ISO 8601), for example
   `commit=<git -C <worktree> rev-parse --short=10 HEAD>`.
5. Run `./gradlew recordReport -Prun=/tmp/soak-import -Ptitle="Soak run"`.
