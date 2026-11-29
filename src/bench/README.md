# Benchmark: rego4k vs OPA wasm (GraalWasm) vs native OPA

Times every case of OPA's v1 conformance suite that expects a result on three engines and writes a
self-contained HTML report (`build/bench/report.html`, d3 inlined).

```sh
./gradlew benchPrepare                                  # cases -> build/bench/cases/NNNN, plus opa build -t wasm
./gradlew benchNative     -PbenchArgs="--passes=10"     # native OPA via opa run --server   -> native.json
./gradlew benchJvm        -PbenchArgs="--passes=10"     # rego4k + wasm on the GraalVM JDK  -> jvm.json
./gradlew benchJvmHotspot -PbenchArgs="--passes=10"     # rego4k on the default HotSpot JDK -> jvm-hotspot.json (optional)
./gradlew benchReport                                   # -> build/bench/report.html
```

`fetchBenchTools` (a dependency of every bench task) downloads the pinned tools into `.bench-tools/`:
the `opa` binary (same version as the conformance suite, `opaVersion` in `gradle.properties`), a GraalVM CE
JDK, and d3 (from the Maven Central webjar). The full run takes roughly 1.5–2 hours; run the steps one at a
time, on an otherwise idle machine, so they don't disturb each other.

Flags (`-PbenchArgs="..."`): `--passes=N`, `--warmupMs=N`, `--sampleMs=N`, `--limit=N` (first N cases, for
smoke tests), `--seed=N`; `benchNative` also takes `--workers=N` (concurrent servers); `benchJvm` takes
`--engines=rego4k,wasm`; `benchReport` takes `--dir=path` to read results from elsewhere.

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
- **Sampling.** One unrecorded warm-up pass, then N passes over the suite in a fresh random order; per visit:
  untimed setup, `warmupMs` of warm-up, then a `sampleMs` loop whose mean time per evaluation is the sample.
- **Statistics** (`Report.kt`). Per-case medians; suite figure = geometric mean of per-case ratios to
  native with a bootstrap CI over cases; the same figure per pass with a t-interval across passes;
  per-case Mann-Whitney U tests.
