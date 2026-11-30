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
- A GraalVM CE JDK.
- d3, from the Maven Central webjar.

A full run takes approximately 1.5 hours on a machine that does no other work.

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
- **Statistics** (`reports/Report.kt`).
  - The report calculates the median of the samples for each case.
  - The suite figure is the geometric mean of the per-case ratios to native OPA. It has a bootstrap CI over the cases.
  - The report also calculates the same figure for each pass, with a t-interval across the passes.
  - The report does a Mann-Whitney U test for each case.
