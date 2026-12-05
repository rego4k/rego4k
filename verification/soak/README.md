# soak

The soak run: fuzzing and mutation testing on one machine for a number of hours, for example 24 or 48. The fuzz gate
runs a fixed set of cases in about a minute, and the nightly runs do one seed and one shard of PIT. The soak run gives
each target of [`verification/fuzz`](../fuzz/README.md) new seeds for as long as it has, and runs PIT on the packages
of the library. It is a separate module because it starts the other tools (the fuzzer, PIT with the tests of each
module) and adds the parts that a long run needs: a schedule, limits on memory and processes, progress that survives a
stop or a reboot, and a report.

`check` does not run the soak run. `check` runs only the fast tests of this module (see [Tests](#tests)).

## Start, stop and continue

```sh
just soak 48                                      # all the targets and all the packages, for 48 h
just soak-focus 24 'partial|shaking'              # only some targets, and only the packages that they examine
./gradlew --no-daemon soak -Phours=48             # the same as `just soak 48`
./gradlew soak -Phours=48 -PdryRun                # print the plan, and run nothing
touch verification/soak/state/STOP                # stop the run
```

`just soak` keeps its progress in `verification/soak/state/`, and `just soak-focus` in `verification/soak/state-focus/`
(git ignores both). `clean` does not delete them. `-Pstate=<dir>` gives another directory, absolute or relative to this module.
- To stop the run, press Ctrl-C, or make the file `STOP` in the state directory. The run stops its child process
  (a round of fuzzing or a batch of PIT), adds the time so far, and writes the report. It deletes `STOP` at the next start.
- Ctrl-C works only with `--no-daemon` (the recipes use it). Then the run is in the process group of the terminal,
  and gets the signal. With a daemon, the run is a child of the daemon: Ctrl-C stops Gradle, but not the run. Then make
  the file `STOP`. After Ctrl-C, Gradle prints that "the daemon has disappeared". This is correct.
- To continue the run after a stop or a reboot, give the same command again. The run continues from its state: the time
  of each phase so far, the rounds and the batches that are done, and the seed of a round that did not end. A round or a
  batch that did not end runs again from its start.
- To make the run longer, give more hours. The run divides the new total again (see [The plan](#the-plan)).
- To start a new run, delete the state directory, or give another `-Pstate`.

The run never commits and never pushes. It writes only to the state directory. To keep its report, add it to
[`verification/reports`](../reports/README.md) with `./gradlew recordReport`.

These options make a short run, for example to examine the fixtures after a change:

```sh
./gradlew soak -Phours=0.2 -Pseconds=10 -Ptargets=shaking -Pstate=build/soak-short
```

- `-Ptargets=<regex>`: only the targets whose name has a match, and only the batches of PIT of the packages that these
  targets examine (`Target.code`).
- `-Pseconds=N`: the time of each target in a round of fuzzing (default 60 s).
- `-Pmutate=<regex>`: only the batches whose name has a match of the regex, for example `core/rego4k.values`.

## The plan

The run has two phases. Only one phase runs at a time, so that each phase has the whole machine:
1. Fuzzing, for the first quarter of the time (12 h of 48 h).
2. PIT, for the rest of the time (36 h of 48 h). If PIT has no more batches, the fuzzing continues until the end.

The reasons for this plan:
- A loaded machine gives false results. PIT stops a slow test at its time limit and counts the mutant as killed, and a
  test with a time limit can fail. Thus the two phases do not share the machine.
- The fuzzing comes first, because its findings are faults of rego4k. A surviving mutant is a gap in the tests. If the
  run stops early, the report has the more important findings.
- The fuzzing gets less time, because it finds most of its groups of differences in the first hours. A new seed
  mostly finds the same groups again.
- All the packages take more than 150 h of PIT (see [Resources](#resources)). Thus the run does the smallest batches
  first: a run that ends early has the summaries of the most packages. With `-Ptargets`, PIT has a few batches, and the
  fuzzing gets the time that is left.

## Fuzzing

Each round is a new JVM that runs the fuzzer (`rego4k.fuzz.FuzzKt` with `--continue`) and adds its rounds and findings
to the state directory:
1. The first round runs the gate of the selected targets, and finds the key of each known difference (`--keys`). A
   finding with such a key is not new.
2. The second round examines the targets with a fixed set of cases, for example `opa/suite`, one time.
3. Each other round has a new random seed, and examines each target for 60 s (`-Pseconds`). The run records the seed
   before the round starts, so a round that did not end runs again with the same seed.

The fuzzer shrinks the smallest cases of each signature of a target, and gives each shrunk case a key (see "Findings
and reports" in the README of the fuzzer). A sample with a new key is a finding: `findings/<id>.yaml` has its smallest
reproduction, and the report has the command that examines it again. If a later round finds the key again, the column
`seen` counts it. The key is a heuristic. Thus a new fault can hide behind a known key, or behind an earlier finding.

A round has 6 threads at most, 2 GB of heap, and for each thread a server of OPA and the processes of `opa eval`.

## Mutation testing

The task `mutationTargets` writes the targets of PIT from the build (`build/soak/mutation-targets.properties`): each
module in `modules` with a main source set, with its classes, sources, test classpath, directory and JVM arguments.
- For `core`, `stdlib-pure` and `bundles-core`, PIT runs as `./gradlew pitest` does: with the tests of the module
  `verification/mutation` (the tests of core, stdlib, provided, impure and bundles-core, and the gate of each target
  of the fuzzer), in the directory of impure.
- For each other module, PIT runs the tests of the module in the directory of the module, because the tests read
  files by a path from that directory.
- PIT does not run the ArchUnit tests, and not `OpaPartialEvaluationTest` (see the build file of `verification/mutation`).

The run makes the batches from the class files, so a new package needs no change. Each batch is one run of PIT:
- A package with more than 64 KB of bytecode has parts of 64 KB at most, so that a stop loses at most one part.
- Packages and parts that follow each other in the order of their names make one batch, up to 64 KB. Each run of PIT
  first runs all its tests, for their coverage. For core and stdlib-pure, this took 6 min at a load of 17.
- The smallest batches run first. Thus a run that ends early has the summaries of the most packages.
- With `-Ptargets`, the batches have only the packages that the targets examine, and PIT runs only the tests in these
  packages and the gate of these targets (`FuzzGateTest` with `fuzz.targets`). For `partial|shaking` on 2026-12-05,
  this gave 15 batches of 764 KB.

Each batch has these settings:
- The threads come from the free memory at the start of the batch: one thread for each 3 GB, at most a third of the
  processors. With less than 6 GB free, the run waits, and examines the memory again each minute.
- The time limit of a test with a mutant is 2 times its normal time, plus 30 s.
- PIT 1.30.2 has no history of its own: its incremental analysis needs the paid Arcmutate. Thus a batch that a stop
  ends runs again from its start.
- PIT writes `mutation/<batch>/mutations.xml` and `index.html`. The run adds the counts of each package to
  `batches.tsv`, and each surviving mutant to `survivors.tsv`.

PIT needs a green suite: if a test fails without a mutant, the batch fails. The run tries a failed batch one more time,
after the other batches. On 2026-12-04, the batch `core/rego4k.partial.evaluation#5of5` of the 48-hour run failed in this
way: `OpaConformanceTest` gives each case 20 s, and a case of `units` in the cached run took longer at a load of 28.5,
with 6.8 GB free and the 2 OPA servers of the fuzz gate in the same JVM. Each case of a test factory is one test of PIT,
so PIT also ran the 2193 calls of `opa eval` of `OpaPartialEvaluationTest` for each of its cases. A focused run does
not run these tests.

## Memory

The machine has 15 GB of memory, and the run must not use it all:
- A child process starts only with enough free memory: 3 GB for a round, and 6 GB for PIT. Else the run waits.
- If less than 1 GB is free while a child runs, the run stops the child. The round or the batch counts as failed, and
  runs again later.
- A round stops with an error if its heap is full (`-XX:+ExitOnOutOfMemoryError`), and does not use the swap.
- The run itself has 512 MB of heap.

## The report

The run writes `report.md` in the state directory after each round and each batch, and at the end. It has the format of
the reports of the fuzzer (see "Findings and reports" in the README of the fuzzer), and the mutation tests: the score of
each package, the surviving mutants with their lines, and the batches that failed or did not start.

At the end, the run prints the status (`complete`, `stopped` or `failed: ...`) and the path of the report.

## What to do with the findings

- A finding of a target: run its command, and follow the steps of "Findings and reports" in the README of the fuzzer.
  If the difference is on purpose (a fault of OPA, or a documented divergence), add it to
  [Divergences from OPA](../../site/content/pages/divergences.md) with its reason.
- A surviving mutant: examine the line in the report of PIT.
  - If a test can find the change, add the test.
  - If the change does not change the behaviour (an equivalent mutant), write it in `HANDOFF.md` with the reason.
- A batch with run errors or `failed`: examine its `pit.log`. Run errors often mean that a minion did not have enough
  memory.

## Resources

The run is for this machine: 12 processors and 15 GB of memory. Run it only when no other work runs, because the
phases use the whole machine, and a loaded machine gives false results (see [The plan](#the-plan)).
- Time: the hours that you give, across all the stops. `-Phours=48` gives 12 h of fuzzing and 36 h of PIT.
- Memory of the fuzzing: the run (512 MB of heap), a round (2 GB of heap), and 6 servers of OPA. About 4 GB.
- Memory of PIT: the run, the main JVM of PIT (1 GB of heap), and a minion for each thread (2 GB of heap, and for core,
  stdlib-pure and bundles-core the servers of OPA of the gate). PIT waits for 6 GB free, and takes 3 GB for each thread.
- Disk: less than 1 GB.
- On 2026-12-03, `rego4k.values` (69 KB, 322 mutants) took 2 h 27 min of PIT with 2 threads. The library had 9.5 MB of
  bytecode, so all the packages take more than 150 h with 4 threads.

## Tests

`check` runs the tests of this module. They examine the schedule, the state, the child processes, the batches, the
command of PIT and the section of PIT in the report. The tests of the rounds, the findings and the report are in
`verification/fuzz`. The real run of PIT is not part of `check`, because one batch of core takes minutes. Use the short
run above.
