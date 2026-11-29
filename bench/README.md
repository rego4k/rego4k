# Benchmark: rego4k vs OPA wasm (GraalWasm) vs native OPA

Times every case of OPA's v1 conformance suite that expects a result on three engines and writes a
self-contained HTML report (`build/bench/report.html`, d3 inlined).

```sh
./gradlew benchPrepare                                   # cases -> build/bench/cases/NNNN, plus opa build -t wasm
./gradlew bench -PbenchArgs="--passes=10 --chunks=10"    # all engines, interleaved; then build/bench/report.html
```

`bench` runs each engine in its own long-lived worker process and interleaves them: every pass is split
into chunks and each chunk is run by every worker in turn (random worker order, one at a time), so all
engines are measured over the same span of time and host drift affects them alike. The workers write
`native.json` (native OPA via `opa run --server`), `jvm.json` (rego4k + wasm on the GraalVM JDK) and
`jvm-hotspot.json` (rego4k on the default HotSpot JDK). Each worker can also be run alone, all passes back
to back, with `benchNative`, `benchJvm` and `benchJvmHotspot`; `benchReport` rebuilds the report.

`fetchBenchTools` (a dependency of every bench task) downloads the pinned tools into `.bench-tools/`:
the `opa` binary (same version as the conformance suite, `opaVersion` in `gradle.properties`), a GraalVM CE
JDK, and d3 (from the Maven Central webjar). The full run takes roughly 1.5 hours on an otherwise idle machine.

Flags: for `bench`, `-PbenchArgs` goes to the driver (`--passes=N`, `--chunks=N`, `--seed=N`) and
`-PworkerArgs` to every worker (`--warmupMs=N`, `--sampleMs=N`, `--limit=N` for a smoke test on the first N
cases). The single-worker tasks take `-PbenchArgs` with `--passes` and the worker flags; `benchNative` also
takes `--workers=N` (concurrent servers), `benchJvm` `--engines=rego4k,wasm`, and `benchReport` `--dir=path`
to read results from elsewhere. Smoke test: `./gradlew bench -PbenchArgs="--passes=2 --chunks=3" -PworkerArgs="--limit=60 --warmupMs=5 --sampleMs=5"`.

## How it works

- **Cases** (`Prepare.kt`). Each case's modules plus `package __bench` with
  `__q contains {<bindings>} if { <query> }`, so every engine evaluates the same rule, `data.__bench.__q`.
  Each engine's result is checked against the suite's `want_result` before it's timed; wrong results and
  unsupported cases are reported as coverage, not timed.
- **rego4k** (`JvmBench.kt`). Compiled once, query prepared once (`Compiled.prepare`), input and data
  pre-parsed; each evaluation is `Prepared.eval(input, data)`.
- **OPA wasm** (`OpaWasm.kt`). GraalWasm through the polyglot API, implementing OPA's wasm ABI host side
  (`env.memory`, `opa_abort`, `opa_println`, `opa_builtinN`). Uses the `opa_eval` fast path: data parsed into
  the heap once; per evaluation, input JSON written to memory, evaluated, result JSON read back. Policies
  that need host-provided builtins (`sprintf`, `crypto.*`, ...) are reported as unsupported.
- **Native OPA** (`NativeBench.kt`). `opa run --server` per case visit; the time is the server's
  `timer_rego_query_eval_ns` metric (evaluation of a cached prepared query only).
  `opa bench` isn't used: it calls `b.StartTimer()`/`b.StopTimer()` around every evaluation, each of which
  stops the world (`runtime.ReadMemStats`), so with many cores a 1 s benchmark takes ~30 s of wall time and
  the reported ns/op roughly doubles.
- **Sampling.** One unrecorded warm-up pass, then N passes over the suite in a fresh random order
  (interleaved across engines as above); per visit: untimed setup, `warmupMs` of warm-up, then a `sampleMs`
  loop whose mean time per evaluation is the sample.
- **Statistics** (`Report.kt`). Per-case medians; suite figure = geometric mean of per-case ratios to
  native with a bootstrap CI over cases; the same figure per pass with a t-interval across passes;
  per-case Mann-Whitney U tests.
