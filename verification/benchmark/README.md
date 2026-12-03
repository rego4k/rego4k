# Benchmark: rego4k vs OPA wasm (GraalWasm) vs native OPA

The benchmark times each case of OPA's v1 conformance suite that expects a result. It times each case on three engines.
Then it writes a self-contained HTML report (`build/bench/report.html`). The report has d3 inlined.

```sh
./gradlew benchPrepare                                   # cases -> build/bench/cases/NNNN, plus opa build -t wasm
./gradlew bench -PbenchArgs="--passes=10 --chunks=10"    # all engines, interleaved; then build/bench/report.html
```

`bench` runs each engine in its own long-lived worker process. It interleaves the workers:
1. It divides each pass into chunks.
2. Each worker runs each chunk in turn. The order of the workers is random, and only one worker runs at a time.

Thus the benchmark measures all engines over the same span of time, and host drift has the same effect on all of them.

The workers write these files:
- `native.json`: native OPA through `opa run --server`.
- `jvm.json`: rego4k and wasm on the GraalVM JDK.
- `jvm-hotspot.json`: rego4k on the default HotSpot JDK.

You can also run each worker alone, with all passes one after the other. To do this, use `benchNative`, `benchJvm` or `benchJvmHotspot`.
`benchReport` builds the report again.

`fetchBenchTools` downloads the pinned tools into `.bench-tools/`. Each bench task depends on it. The tools are:
- The `opa` binary. It has the same version as the conformance suite (`opaVersion` in `gradle.properties`).
  `fetchOpa` downloads only this binary. If `.bench-tools/opa` has a different version, the task downloads it again.
  `-PopaVersion=<tag>` gives a different version.
- A GraalVM CE JDK.
- d3, from the Maven Central webjar.

A full run takes approximately 1.5 hours on a machine that does no other work.

## Thresholds

The thresholds stop a change that makes rego4k much slower without a decision. They find large changes only, for
example 1.6 times slower. They do not find a change of 5%, because the noise of a shared machine is larger than that.

```sh
./gradlew benchGate        # every 10th case (227 cases), about 6 minutes; for each push
./gradlew benchNightly     # all the cases (2270 cases), 3 passes; for each night
./gradlew benchThresholds  # compares the results of the last run with the thresholds again
```

`benchGate` and `benchNightly` run only two workers, interleaved: native OPA and rego4k on HotSpot (JDK 21). Then they
write the report and run `benchThresholds`. After `bench -Photspot`, `benchThresholds` also works.

`benchThresholds` (`thresholds/ThresholdCheck.kt`) reads `thresholds.txt`. It fails for these results:
- The ratio of a group is more than the maximum of the group. The ratio is the geometric mean, over the cases of the
  group, of the median time of rego4k divided by the median time of native OPA.
- rego4k gives a wrong result or an error for a case that native OPA gets right.
- A category of the suite is in no group, or in more than one group. A new version of OPA can add categories.

The check uses the ratio to native OPA, not the time of rego4k. The two engines run interleaved on the same machine,
so a slower machine changes both times, and the ratio changes much less.
The groups divide the categories by the code that they use: the language, collections, strings, encodings, GraphQL,
crypto and the others. A slower builtin changes the ratio of its group much more than the ratio of all the cases.

### The noise and the margin

The thresholds come from 3 runs of `benchGate` on one commit (2026-12-02), after the fixes that made rego4k 3 times
faster. The machine was shared, with 12 cores (Linux aarch64). The mean load average of the runs was 15.6, 12.1 and
14.1. The machine had at least 3.6 GB of free memory in each run. The table gives the ratio of each run:

| group | run 1 | run 2 | run 3 | maximum in `thresholds.txt` |
|---|---|---|---|---|
| all | 0.231 | 0.254 | 0.235 | 0.35 |
| language | 0.217 | 0.216 | 0.206 | 0.30 |
| collections | 0.184 | 0.223 | 0.197 | 0.30 |
| strings | 0.235 | 0.261 | 0.241 | 0.35 |
| encodings | 0.170 | 0.235 | 0.204 | 0.35 |
| graphql | 0.371 | 0.434 | 0.339 | 0.60 |
| crypto | 0.683 | 0.733 | 0.786 | 1.05 |
| other | 0.181 | 0.222 | 0.219 | 0.30 |

In these runs, native OPA took 13.6 µs to 15.7 µs (the geometric mean), and rego4k 3.4 µs to 3.6 µs.

The ratio changes less than the times, but it is not constant. The first thresholds (2026-12-01) came from 4 runs
at a load of 11, 40, 50 and 45:
- In one run, both engines took approximately 1.9 times as long as in the first run. The ratio of all the cases
  changed by 4%.
- In another run, native OPA took 1.8 times as long as in the first run, and rego4k 2.2 times. The ratio changed by
  26%. A very high load makes rego4k slower than native OPA, because the JIT compiler and the garbage collector of
  the JVM must wait for the processor.
- Native OPA uses all the cores (`GOMAXPROCS`), so the load of other processes changes its time too.
- A machine without free memory uses its swap, and a measurement is then not valid. Examine the free memory
  (`free -g`) before a run.

A small group, for example `encodings` with 13 cases, changes more than a large group.

Each maximum is the largest ratio of the 3 runs, multiplied by 1.3 and rounded up to 0.05. Thus `benchGate` fails if
rego4k becomes approximately 1.3 to 1.6 times slower, and at a very high load a smaller slowdown can fail it. The
runners of GitHub Actions have 4 cores and x86-64 processors. If the ratios there are different, measure them again on
the runners and change `thresholds.txt`.

Two deliberate slowdowns examined the first thresholds (the maximum of `all` was 1.15, and of `crypto` 1.95). A
temporary change made them, and the change was not committed:
- A wait of 8 µs in each evaluation of rego4k (the median evaluation takes about 8 µs). `benchGate` failed: the ratio
  of all the cases was 1.356, and 5 of the 7 groups were above their maximum.
- A wait of 30 µs in each call of an `io.jwt.*` builtin. `benchGate` passed: the ratio of `crypto` was 1.831, below
  its maximum of 1.95. Only 14 cases are in `crypto`, so its margin is large. A slower builtin must make its group
  approximately 1.7 times slower before `benchGate` fails.

To change a threshold, run `benchGate` 3 times, and examine the largest ratio of each group. Put the new maximum in
`thresholds.txt` with the reason in the commit message. Lower a threshold after a change that makes rego4k much faster.

## Flags

- For `bench`, `-PbenchArgs` goes to the driver: `--passes=N`, `--chunks=N`, `--seed=N`.
- For `bench`, `-PworkerArgs` goes to each worker:
  - `--sampleMs=N`: the length of the loop for one sample (default 20).
  - `--every=N`: time every Nth case only. The selection includes all categories.
  - `--limit=N`: time the first N cases only, for a smoke test.
  - `--stableWindows0=N` and `--maxWarmupMs0=N`: the warm-up in pass 0 (defaults 10 and 8000).
  - `--stableWindows=N` and `--maxWarmupMs=N`: the warm-up in the recorded passes (defaults 3 and 2000).
- The single-worker tasks take `-PbenchArgs` with `--passes` and the worker flags.
- `benchNative` also takes `--workers=N` (the number of concurrent servers).
- `benchJvm` also takes `--engines=rego4k,wasm`.
- `benchReport` also takes `--dir=path`. This flag reads the results from a different directory.

To do a smoke test, run `./gradlew bench -PbenchArgs="--passes=2 --chunks=3" -PworkerArgs="--limit=60 --maxWarmupMs0=100 --maxWarmupMs=20 --sampleMs=5"`.

## How it works

- **Cases** (`cases/Prepare.kt`). Each case has the modules of the conformance case and `package __bench` with
  `__q contains {<bindings>} if { <query> }`. Thus all engines evaluate the same rule, `data.__bench.__q`.
  Before the benchmark times an engine on a case, it compares the result of the engine with the `want_result` of the suite.
  The report shows wrong results and unsupported cases as coverage. The benchmark does not time them.
- **rego4k** (`timings/JvmBench.kt`). The harness compiles the policy one time and prepares the query one time (`Compiled.prepare`).
  It parses the input and the data before the timing starts. Each evaluation is `Prepared.eval(input, data)`.
- **OPA wasm** (`engines/OpaWasm.kt`). The harness uses GraalWasm through the polyglot API. It implements the host side of the OPA wasm ABI
  (`env.memory`, `opa_abort`, `opa_println`, `opa_builtinN`). It uses the `opa_eval` fast path:
  1. It parses the data into the heap one time.
  2. For each evaluation, it writes the input JSON to memory, evaluates the policy, and reads the result JSON back.

  If a policy needs builtins that the host must supply (`sprintf`, `crypto.*`, ...), the report shows the case as unsupported.
- **Native OPA** (`timings/NativeBench.kt`). The harness starts `opa run --server` for each case visit. The time is the
  `timer_rego_query_eval_ns` metric of the server. This metric is only the evaluation of a cached prepared query.
  The harness does not use `opa bench`. `opa bench` calls `b.StartTimer()`/`b.StopTimer()` around each evaluation.
  Each of these calls stops the world (`runtime.ReadMemStats`). Thus, on a machine with many cores, a 1 s benchmark takes approximately 30 s of wall time.
  Also, the ns/op value that it reports becomes approximately two times larger.
- **Samples.** The benchmark does one warm-up pass that it does not record. Then it does N passes over the suite.
  Each pass uses a new random order of cases, and the engines are interleaved as described above. Each visit has these steps:
  1. The harness sets up the engine. It does not time this step.
  2. The engine does a warm-up until its speed stops improving (`Warmup` in `Common.kt`).
     The warm-up measures windows of 10 ms (20 ms in pass 0). It stops when 3 consecutive windows (10 in pass 0)
     are not more than 3% faster than the best window, or after 2 s (8 s in pass 0).
  3. The harness runs a loop for `sampleMs`. The mean time per evaluation in this loop is the sample.
- **Statistics** (`reports/Report.kt`, with the t-interval and the Mann-Whitney U test in `Statistics.kt`).
  - The report calculates the median of the samples for each case.
  - The suite figure is the geometric mean of the per-case ratios to native OPA. It has a bootstrap CI over the cases.
  - The report also calculates the same figure for each pass, with a t-interval across the passes.
  - The report does a Mann-Whitney U test for each case.
