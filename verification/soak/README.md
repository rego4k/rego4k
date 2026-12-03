# soak

The soak run: fuzzing and mutation testing on one machine for a number of hours, for example 48. The fuzz gate runs a
fixed set of seeds in minutes, and the nightly runs do one seed and one shard of PIT. The soak run uses new seeds,
every transformation and both forms of native OPA for as long as it has. It also runs PIT on every package of the
library modules, not only on `core` and `stdlib-pure`. It is a separate module because it starts the other tools
(`verification/fuzz`, PIT with the tests of each module) and adds the parts that a long run needs: a schedule, limits
on memory and processes, progress that survives a stop, and a report.

`check` does not run the soak run. `check` runs only the fast tests of this module (see [Tests](#tests)).

## Start, stop and continue

```sh
just soak 48                                  # the same as the next line
./gradlew --no-daemon soak -Phours=48         # start the run, or continue it
./gradlew soak -Phours=48 -PdryRun            # print the plan, and run nothing
touch verification/soak/state/STOP            # stop the run
```

The run keeps its progress in `verification/soak/state/` (git ignores it). `clean` does not delete it.
`-Pstate=<dir>` gives another directory, absolute or relative to this module.
- To stop the run, press Ctrl-C, or make the file `STOP` in the state directory. The run stops its child process
  (a round of fuzzing or a batch of PIT), adds the time so far, and writes the report. It deletes `STOP` at the next start.
- Ctrl-C works only with `--no-daemon` (`just soak` uses it). Then the run is in the process group of the terminal,
  and gets the signal. With a daemon, the run is a child of the daemon: Ctrl-C stops Gradle, but not the run. Then make
  the file `STOP`. After Ctrl-C, Gradle prints that "the daemon has disappeared". This is correct.
- To continue the run after a stop or a reboot, give the same command again. The run continues from its state:
  the time of each phase so far, the rounds and the batches that are done, and the seed of a round that did not end.
  A round or a batch that did not end runs again from its start.
- To make the run longer, give more hours. The run divides the new total again (see [The plan](#the-plan)).
- To start a new run, delete the state directory, or give another `-Pstate`.

The run never commits and never pushes. It writes only to the state directory and to the build directory of
`verification/mutation` (the output of the fuzz gate in PIT).

These options make a short run, for example to examine the fixtures after a change:

```sh
./gradlew soak -Phours=0.1 -Pprograms=50 -Pmutate='http4k-json/' -Pstate=build/soak-short
```

- `-Pprograms=N`: the generated programs of each round (default 5000).
- `-Pmutate=<regex>`: only the batches whose name has a match of the regex, for example `core/rego4k.values`.

## The plan

The run has two phases. Only one phase runs at a time, so that each phase has the whole machine:
1. Fuzzing, for the first quarter of the time (12 h of 48 h).
2. PIT, for the rest of the time (36 h of 48 h). If PIT has no more batches, the fuzzing continues until the end.

The reasons for this plan:
- A loaded machine gives false results. PIT stops a slow test at its time limit and counts the mutant as killed.
  rego4k stops a case after 5 s and gives `rego4k_timeout`. Thus the two phases do not share the machine.
- The fuzzing comes first, because its findings are faults of rego4k: rego4k gives another result than OPA. A
  surviving mutant is a gap in the tests. If the run stops early, the report has the more important findings.
- The fuzzing gets less time, because it finds most of its groups of differences in the first hours. A new seed
  mostly finds the same groups again.
- PIT gets the most time, and it cannot finish in 48 h. On 2026-12-03, PIT took 2 h 27 min with 2 threads for
  `rego4k.values` (69 KB of bytecode). On 2026-12-03, the library had 9.5 MB of bytecode in 34 modules. At that rate, all the
  packages take more than 150 h with 4 threads. The packages of the other modules have fewer tests, and no fuzz gate,
  so they are faster. Thus the run does the smallest batches first: a run that ends early has the summaries of
  the most packages. The large packages of `core` and `stdlib-pure` come last, and the nightly `pitest` also mutates
  them, one shard each night.

## Fuzzing

Each round is a new JVM (`rounds/Round.kt`) with these steps:
1. The first round of the run takes the mutated cases of the conformance suite. Each later round takes a new random
   seed, and makes 5000 generated programs with all their transformations, and 1000 programs of the rule index. The
   run records the seed in `run.properties` before the round starts, and in `rounds.tsv` when it ends.
2. The round compares rego4k with `opa eval` on each case, and with `opa run --server` on each case that the server can
   run correctly (not strict, no `print`, an input that is not `null`).
3. It groups the differences by the engine of OPA, the signature and the transformation. It shrinks the smallest case
   of each group with the shrinker of `verification/fuzz`.
4. It gives each shrunk case a key. If rego4k gives an error, or OPA gives a compile error (`rego_*`), the key is the
   signature. Else the key is the signature and the builtins that the case calls, operators included (for example
   `VALUES | calls: plus, regex.match`). See `key` in `rounds/Samples.kt` for the reasons.

At each start, the run finds the keys of the known differences in the same way: it runs the cases of
`verification/fuzz/known-differences.txt`, and shrinks each one (`known.tsv`). A sample with a known key is not a
finding. A sample with a new key is a finding: the run copies its reproduction to `findings/<id>.yaml`. If a later
round finds the key again, the column `seen` counts it.

The key is a heuristic. Two different faults with the same signature and the same builtins have the same key. Thus a
new fault can hide behind a known key, or behind an earlier finding. Each round keeps all its samples in
`rounds/<n>/`, so that you can examine them.

Each worker thread (half of the processors, 8 at most) has its own rego4k, one `opa run --server` and the `opa eval`
processes of its cases. The engines of `verification/fuzz` start a new server when the server stops or when a case
changes the shared empty values of OPA. The round has 3 GB of heap. When the round ends, its JVM stops, and with it
the OPA servers and the threads of rego4k that hit their time-out.

## Mutation testing

The task `mutationTargets` writes the targets of PIT from the build (`build/soak/mutation-targets.properties`): each
module in `modules` with a main source set, with its classes, sources, test classpath, directory and JVM arguments.
- For `core` and `stdlib-pure`, PIT runs as `./gradlew pitest` does: the tests of the module `verification/mutation`
  (core, stdlib, provided and impure, and the fuzz gate), in the directory of impure.
- For each other module, PIT runs the tests of the module in the directory of the module, because the tests read
  files by a path from that directory.
- PIT does not run the ArchUnit tests and the README tests, as in `./gradlew pitest`.

The run makes the batches from the class files, so a new package needs no change. Each batch is one run of PIT:
- A package with more than 64 KB of bytecode has parts of 64 KB at most, so that a stop loses at most one part.
- Packages and parts that follow each other in the order of their names make one batch, up to 64 KB. Each run of PIT
  first runs all its tests, for their coverage. For core and stdlib-pure, this took 6 min at a load of 17 (the fuzz
  gate alone took 131 s). Thus a batch for each small package costs too much. On 2026-12-03, the library had 201 batches.
- The smallest batches run first. Thus a run that ends early has the summaries of the most packages.

Each batch has these settings:
- The threads come from the free memory at the start of the batch: one thread for each 3 GB, at most a third of the
  processors. With less than 6 GB free, the run waits, and examines the memory again each minute. In an earlier run, a
  minion of PIT died of memory with less than 6 GB free.
- The time limit of a test with a mutant is 2 times its normal time, plus 30 s. PIT's defaults (1.25 times, plus 4 s)
  stop slow tests on a loaded machine.
- PIT 1.30.2 has no history of its own: its incremental analysis needs the history plugin of the paid Arcmutate.
  Thus the run continues at the level of the batches. A batch that a stop ends runs again from its start.
- PIT writes `mutation/<batch>/mutations.xml` and `index.html`. The run adds the counts of each package to
  `batches.tsv`, and each surviving mutant to `survivors.tsv`.

If PIT fails for a batch, for example because a test fails without a mutant, the batch gets the status `failed`, and
the run continues with the next batch. The log is `mutation/<batch>/pit.log`. To run a failed batch again, delete its
line in `batches.tsv`.

## The report

The run writes `report.md` in the state directory after each round and each batch, and at the end. It has:
- a summary: the time of each phase, the counts of the rounds and of the batches, and the machine (load, free memory,
  the disk of the state directory),
- the new differences from OPA, with links to their reproductions,
- each round: its mode, seed, time, counts, the load and the free memory at its start,
- each package of each batch: killed, survived, no coverage, timed out, run errors, and the threads, time, load and free
  memory of its batch, with a link to the report of PIT,
- the failed batches, with the first error of the log of PIT,
- the surviving mutants of each batch, with the class, the line and the mutator.

At the end, the run prints the status (`complete`, `stopped` or `failed: ...`) and the path of the report.

## What to do with the findings

- A difference from OPA: examine the reproduction (`findings/<id>.yaml`). A case `g<seed>-<n>/<transformation>` comes
  again with `./gradlew fuzz -Pseed=<seed> -Pcase=<n>`.
  - If rego4k is wrong, correct it, and add the case to `modules/builtins/stdlib-impure/src/test/kotlin/rego4k/cases/`.
  - If the difference is on purpose (a fault of OPA, or a documented divergence), add it to
    [Divergences from OPA](../../README.md#divergences-from-opa) with its reason.
- A surviving mutant: examine the line in the report of PIT.
  - If a test can find the change, add the test.
  - If the change does not change the behaviour (an equivalent mutant), write it in `HANDOFF.md` with the reason, as
    for the earlier runs (see "Mutation testing" in the [README](../../README.md#mutation-testing)).
- A batch with run errors or `failed`: examine its `pit.log`. Run errors often mean that a minion did not have enough
  memory.

## Resources

The run is for this machine: 12 processors and 15 GB of memory. Run it only when no other work runs, because the
phases use the whole machine, and a loaded machine gives false results (see [The plan](#the-plan)).
- Time: the hours that you give, across all the stops. `-Phours=48` gives 12 h of fuzzing and 36 h of PIT.
- Memory of the fuzzing: the run (512 MB of heap), a round (3 GB of heap), and 6 OPA servers. About 5 GB.
- Memory of PIT: the run, the main JVM of PIT (1 GB of heap), and a minion for each thread (2 GB of heap, and for core
  and stdlib-pure the 2 OPA servers of the fuzz gate). PIT waits for 6 GB free, and takes 3 GB for each thread. With
  15 GB free, it gets 4 threads, the maximum for 12 processors.
- Disk: less than 1 GB. A round of 5000 programs writes about 120 KB, so 12 h of fuzzing writes about 60 MB. A batch
  of PIT writes 0.1 MB to some MB of reports.

The numbers of the short runs of 2026-12-03, on this machine, with other agents at work (load 11 to 42, 1 GB to
9 GB free):
- A round of 5000 programs (about 50000 comparisons) took 90 s to 106 s. Thus 12 h give about 450 rounds and 20 million
  comparisons. The first round, the conformance suite, took 34 s to 42 s (9596 comparisons).
- Each round of 500 programs gave 0 to 5 new keys (47 rounds, 83 findings in total). Thus expect some hundred findings
  in 12 h. Most of them come again in later rounds: the report puts the keys that come most often first.
- PIT on `http4k-json` (1 package, 8 mutants) took 2 s: 5 killed, and 3 survived (null checks of the Kotlin compiler).
- PIT on `core/rego4k.ast.annotations` (5 mutants) took 7 min 27 s: 5 min 52 s for the coverage, and 1 min 34 s for
  the mutants. All 5 were killed.
- PIT cannot finish all the batches in 36 h. On 2026-12-03, `rego4k.values` (69 KB, 322 mutants) took 2 h 27 min with
  2 threads. Core and stdlib-pure have 6 MB of bytecode. Expect the run to finish the batches of the other modules,
  and part of core and stdlib-pure. A second run with the same state continues with the batches that are left.

## Tests

`check` runs the tests of this module. They examine the schedule, the state, the child processes, the batches, the
command of PIT, the report of PIT, the findings and the report. `RoundTest` runs two short rounds against the opa
binary (in `OPA_BIN` or in `.bench-tools/opa`). Without the binary, it does not run. The tests take about 12 s. The real
run of PIT is not part of `check`, because one batch of core takes minutes. Use the short run above.
