# Testing and verification

How do you know that rego4k gives the same results as OPA? You shouldn't have to take our word for it, so this page
describes everything we do to check, and how fast rego4k is compared to OPA.

## Performance

We measure the speed of rego4k on the cases of [OPA's v1 conformance
suite](https://github.com/open-policy-agent/opa/tree/v1.23.0/v1/test/cases/testdata), because we know what the right
answers are. Before the benchmark times an engine on a case, it checks that the engine gets the case right.

It leaves out the cases that expect an error, and the ones with no expected result, because there's nothing to compare.
The last full run timed **1135 of the 2538** cases, on three engines:

- **native [OPA](https://www.openpolicyagent.org)**
- **OPA's WebAssembly build** in [GraalWasm](https://www.graalvm.org/latest/reference-manual/wasm/), the WebAssembly
  engine of GraalVM
- **rego4k**

On 2026-12-04, we ran `benchGate` on an **idle machine**, and rego4k took 0.363 of the time of native OPA. That's about
2.8 times as fast, and it's the number on the home page.

You'll want to know how we got there, because it hasn't always gone well:

- The last full run (1135 cases, 4 passes) gave these **geometric means** of the time, as a ratio of native OPA's time:
  **rego4k** 0.27 (95% CI 0.265–0.281), **native OPA** with `opa build -O=1` and `GOGC=400` 0.38, and **the WebAssembly
  build** 0.33, over the 732 cases that it supports without builtins from the host.
- After that run, commit `4e0921c` (2026-11-30) made rego4k approximately 2.5 times slower, because it built the **rule
  index** again for each evaluation. The ratio was 0.67.
- We fixed it, and on 2026-12-02 three runs of `benchGate` gave a **ratio** of 0.23 to 0.25 on HotSpot (rego4k 3.4 µs to
  3.6 µs, native OPA 13.6 µs to 15.7 µs). See "Finding" in [HANDOFF.md](HANDOFF.md).

These policies are **small**, and take microseconds to evaluate. Most of that is the **fixed cost** of an evaluation, so
the results don't tell you how fast a large policy will be.

The engines take turns over the same span of time, and each case runs many times. The [benchmark
README](verification/benchmark/README.md) explains the method, and how to run it yourself.

## Verification

Coding agents wrote most of the engine code of rego4k. If that makes you doubt it, we agree with you. An agent can write
a bug and then write a test that expects it, so the fact that the code passes its own tests doesn't prove much.

So we look for **independent evidence**. Each layer below compares rego4k with the OPA 1.23.0 binary, or with a
published specification.

### The layers

1. **OPA's conformance suite.** All **2538 cases** of OPA's v1 suite pass, with OPA's expected results and error codes.
   `check` runs the suite again with a **tracer** on each evaluation, and once more with each case **shaken** to only
   its reachable rules and builtins. The results must not change.

2. **Cases from the OPA binary.** We have about 2400 more cases in 72 YAML files, in the format of OPA's suite. Each
   **expected result** or error comes from a run of the OPA binary. They cover each fault that the other layers found.
   `check` also runs them with the **RE2** engine.

3. **Differential fuzzing against the OPA binary.** The **fuzzer** writes programs that no person would think of, from
   the types of the builtins and with **adversarial values**, and runs each one in rego4k and in OPA. It also runs each
   program after some **transformations**, for example:

   - the same program with different line breaks
   - the `with` modifiers in the opposite order
   - the program in the body of a rule
   - the program with strict builtin errors
   - the partial evaluation of the program

   It **compares** the raw JSON, the solutions as a multiset, the error codes and the messages.

   - The **fuzz gate** (4500 programs, about 30000 cases) runs before each commit. It fails for a new difference, and
     also when a known difference disappears. Each of the **28 known differences** has a reason: the exact arithmetic of
     rego4k, a fault in OPA, or another form of a residual query (see [Divergences from OPA](/divergences/)).
   - The gate uses **`Re2Engine`**, the regex engine of OPA.
   - Each **night**, a run of 50000 programs uses a new seed.
   - A separate **mode** (`-Pmode=index`) shows which rules each engine evaluates, to compare the rule index with OPA's.

4. **Ports compared on many inputs.** Sometimes we have to copy a Go library, such as
   [gqlparser](https://github.com/vektah/gqlparser), [jwx](https://github.com/lestrrat-go/jwx), `crypto/x509`,
   `encoding/json` or [gojsonschema](https://github.com/xeipuuv/gojsonschema). We then compare the **port** with the OPA
   binary on many inputs. For example, about 4000 **GraphQL schemas**, and 193 **JSON texts** for `json.unmarshal`.

5. **Old against new.** If we make a large change to the parser, the compiler or the evaluator, it must give the same
   results as before, on tens of thousands of inputs, including inputs that fail. For example, the **trampolined
   evaluator** ran about 68000 fuzz cases on both versions, and the **parser** changes ran up to 192000 inputs.

6. **External tools.** **OPA** loads, runs and verifies the **bundles** that rego4k writes and signs.
   [cosign](https://docs.sigstore.dev/cosign/), the signing tool of the Sigstore project, verifies the **decisions**
   that [`rego4k-signing-signer`](/docs/modules/#rego4k-signing-signer) signs.

7. **Long and large inputs.** It's easy to write an evaluator that works until someone gives it a very long policy. So
   we test these on a **512 KB stack**:

   - bodies of 20000 expressions
   - chains of 10000 rules
   - 10000 nested brackets
   - collections of 100000 elements

   A test also fails if the time of size n is more than **30 times** the time of size n / 10. This finds a **quadratic**
   or **exponential** step on any machine.

8. **Mutation testing.** [PIT](https://pitest.org), a mutation testing tool for the JVM, breaks the code on purpose, and
   checks that a test notices. If no test does, we've found a gap.

9. **Benchmark thresholds.** rego4k must not get much **slower** than native OPA, measured in the same run.

10. **Static checks.** We'd like a person to be able to read the code, so `check` keeps it small and tidy. It fails for
    each of these:

    - a **warning** of the compiler
    - a **declaration** that nothing uses
    - an unused **import**
    - a **package** with more than 7 files, unless we've allowed it
    - a **dependency** between packages that the layers do not allow ([ArchUnit](https://www.archunit.org/), a library
      that tests the architecture of Java code)

Where rego4k differs from OPA on purpose, you'll find the reason in [Divergences from OPA](/divergences/).

### Humans design the API

Agents built the **engine**: the parser, the compiler, the evaluator and the ports of the builtins. The layers above
tell us whether it's correct.

But no test can tell us whether an API is easy to use. Only a person can judge that, so a **person** designs the **API**
that you call. For example, we decided that:

- A **document** is a `Value`, and **JSON** is only at the edge.
- A **module** has the types `RegoFileName` and `RegoFile`, so you can't swap two strings by mistake.
- Each **builtin** is `Builtin.Pure`, `Builtin.Provided` or `Builtin.Impure`, and you add **sets of builtins** with `+`.
- `RevisionHashTreatment` and `MetadataBlocks` are **enums**, so each call shows its choice.
- **Package names** are plural, and the **file system** shows the concepts of the domain.

### When the layers run

Some of these take seconds, and some take days, so we can't run them all on each commit:

| Layer | Command | When |
|---|---|---|
| The unit tests, the 2538 cases of OPA's conformance suite and the cases of rego4k | `./gradlew check` | each commit (pre-commit hook), each push |
| The fuzz gate: 4500 generated programs, compared with native OPA | `./gradlew fuzzGate` | each commit (pre-commit hook), each push |
| The benchmark thresholds on every 10th case | `./gradlew benchGate` | each push |
| The benchmark thresholds on all the cases | `./gradlew benchNightly` | each night |
| The long fuzz run: 50000 programs with the date as the seed | `./gradlew fuzzNightly` | each night |
| A part of the mutation testing of core and stdlib, against the tests and the fuzz gate | `./gradlew pitest` | each night |
| The tests and the fuzz gate against the latest release of OPA, if it is not the pinned version | the workflow `opa-latest` | each day |
| The soak run: new seeds against `opa eval` and `opa run --server`, and PIT on every package of the library | `./gradlew soak -Phours=48` | by hand, on a machine with no other work |

### Benchmark thresholds

A limit in milliseconds wouldn't work here, because it'd fail on a slow machine. So we compare rego4k with native OPA,
**interleaved** on the same machine. If the machine is slower, both of them are, and the **ratio** changes much less
than the times.

[verification/benchmark/thresholds.txt](verification/benchmark/thresholds.txt) has the maximum ratio. There's one for
all the cases, and one for each **group of categories**, such as `strings` or `crypto`.

The **margins** only find large changes. On a machine with a low load, `benchGate` fails if rego4k becomes approximately
1.6 times slower. See "Thresholds" in [verification/benchmark/README.md](verification/benchmark/README.md).

### Mutation testing

Tests can run every line of the code and still not notice when it's wrong. To find out whether ours do, `./gradlew
pitest` runs [PIT](https://pitest.org) on the main code of [`rego4k-core`](/docs/modules/#rego4k-core) and
[`rego4k-builtins-stdlib-pure`](/docs/modules/#rego4k-builtins-stdlib-pure).

PIT makes small changes (**mutants**) to the bytecode, for example a changed operator or a removed call, and runs the
tests against each one. A mutant that no test finds is a **survivor**, and it shows a gap in the tests.

This is slow, so `check` doesn't do it. `rego4k.values` has 322 mutants and 2% of the bytecode, and PIT took **2 h 27
min** for it with 2 threads. All the classes would take too long for one night, so `-Pshard=k/50` divides them, sorted
by name, into 50 **shards** with about the same size of bytecode. We do one shard each night, so it takes **50 nights**
to get through them all.

If you want to try it on **one package**, use `-Pmutate=rego4k.values.*`. The **report** is in
`verification/mutation/build/reports/pitest/`.

The first run, on `rego4k.values`, killed 292 of the 322 mutants (91%). These are the **scores** of the runs of
2026-12-03, before and after we wrote tests for the gaps. (PIT counts a mutant that it stops at the time limit as
killed.)

| package | mutants | killed | killed after the new tests |
|---|---|---|---|
| `rego4k.values` | 322 | 303 (94%) | 305 (95%) |
| `rego4k.caches` | 61 | 51 (84%) | 55 (90%) |
| `rego4k.builtins.contexts` | 16 | 8 (50%) | 13 (81%) |

The mutants that are left are all **equivalent**, which means that the change doesn't change the behaviour. Most of them
remove a **null check** of the Kotlin compiler on a value that is never null. `HANDOFF.md` gives the reason for each
one.

PIT runs these layers against each mutant:

- the **tests** of core, stdlib and impure. The tests of
  [`rego4k-builtins-stdlib-impure`](/docs/modules/#rego4k-builtins-stdlib-impure) have the conformance suite and the
  cases of rego4k, because only that module has the full library
- the **fuzz gate**, as the JUnit test `FuzzGateTest` in `verification/mutation`

It runs the **fastest** tests first, and stops at the first one that fails. The fuzz gate takes about **30 s**, so it
only runs for the mutants that the faster tests don't find. A **JUnit test** is the simplest way to get this order
without a plugin. It has its own module, `verification/mutation`, so that `check` doesn't need the opa binary.

PIT doesn't run the **benchmark**, so it can't find a mutant that makes rego4k **slower but not wrong**. There are two
reasons:

- PIT changes a class only in its **own JVM**. The benchmark runs rego4k in a separate JVM, interleaved with native OPA.
- A benchmark of one mutant takes **minutes**, and core and stdlib have thousands of mutants.

It does stop a mutant that makes a test much slower, and counts it as found (**`TIMED_OUT`**). The **time limit** of a
test is 1.25 times its normal time, plus 4 s. If somebody commits a slower change that stays within this, `benchNightly`
should find it.

PIT also knows nothing about **Kotlin**. There's a Kotlin plugin in [Arcmutate](https://www.arcmutate.com/), the
commercial extensions of PIT, but it needs a paid licence, so we use plain PIT. It removes some mutants in the code that
the Kotlin compiler **generates**, but not all, so some survivors are in places like the `equals` of a data class.

### The GitHub Actions build

We run all of this on GitHub Actions, in these workflows:

- **`build`**: [.github/workflows/build.yml](.github/workflows/build.yml) runs for each push and pull request. It has
  three jobs that run in parallel, each on its own runner: `check`, `fuzz-gate` and `benchmark` (`benchPrepare`, then
  `benchGate`). The benchmark doesn't share its runner with the other jobs, because they'd slow it down.
- **`nightly`**: [.github/workflows/nightly.yml](.github/workflows/nightly.yml) runs each night at 02:00 UTC, and when
  you start it ("Run workflow"). Its jobs are `benchmark` (`benchNightly`), `fuzz` (`fuzzNightly`) and `mutation`
  (`pitest`). A new difference in the long fuzz run doesn't fail the job, so you need to look at its report.
- **`opa-latest`**: [.github/workflows/opa-latest.yml](.github/workflows/opa-latest.yml) runs each day the checks
  against the latest release of OPA. See [The latest release of OPA](/verification/#the-latest-release-of-opa).
- **`demo`**: [.github/workflows/demo.yml](.github/workflows/demo.yml) deploys the demo to Heroku on each push to
  `main`. Its comments give the secret and the variable that it needs.
- **`release`** and **`reproduce`**: [.github/workflows/release.yml](.github/workflows/release.yml) releases to Maven
  Central and attests the build provenance of each file.
  [.github/workflows/reproduce.yml](.github/workflows/reproduce.yml) builds a release again and compares each file with
  Maven Central. Both run only by hand. See [Verify a jar](/project/#verify-a-jar).

The jobs get the **tools** with `./gradlew fetchBenchTools` (pinned versions, with checksums). They keep the **Gradle
caches** and `.bench-tools` between runs.

To see the results:

1. Open the "Actions" tab of the repository on GitHub, and select the workflow `build`, `nightly` or `opa-latest`.
2. Select a run. The page shows each job with a mark for success or failure.
3. Select a job to see its log. The log of `benchGate` and `benchNightly` has the table of the ratios and the maximums.
4. Download the files from the "Artifacts" part at the bottom of the page of the run:
   - `benchmark`: `report.html` and the results of the benchmark.
   - `fuzz-nightly`: the report of the long fuzz run, with one YAML file for each group of differences.
   - `mutation-report`: the report of PIT. Open `index.html`.
   - `conformance-report`: the result of each conformance case. The `check` job keeps it only if it fails.
   - `opa-latest`: the page and the reports of the checks against the latest release of OPA.

### The latest release of OPA

OPA doesn't stand still. A new release can add cases to the conformance suite, change a builtin or add a builtin, and
we'd like to know about it before you do. But our build uses a **pinned version** of OPA (`opaVersion` in
`gradle.properties`), so it wouldn't notice.

So [.github/workflows/opa-latest.yml](.github/workflows/opa-latest.yml) runs each day at **04:00 UTC**, and when you
start it. It leaves the pinned version alone, and has two jobs:

1. **`latest`** gets the tag of the latest release from the GitHub API. If the tag is the pinned version, the job
   summary says so, and the workflow passes.
2. **`compatibility`** runs only if the latest release is not the pinned version. It does these steps:
   1. `fetchOpa -PopaVersion=<tag>` downloads the opa binary of the release, and examines its published checksum.
      `OPA_BIN` is this binary in all the later steps.
   2. **`tests`**: `./gradlew test -PopaVersion=<tag>` runs the conformance suite of the release, and all the other
      tests. These tests also compare rego4k with the new binary, for example:
      - `OpaContractTest` (`opa run --server`),
      - the contract tests of `verification/capabilities`,
      - `OpaFormatTest` (`opa fmt`),
      - `ParseModuleMessagesTest`,
      - `BuiltinDescriptionsTest` (`opa capabilities`),
      - `HttpSendOpaTest`.
   3. **`fuzz-gate`**: the fuzz gate with the new binary. It compares the differences with `known-differences.txt` of
      the pinned version. A known difference does not fail it. A new difference, a changed difference and a difference
      that is gone fail it.
   4. **`fuzz`**: `fuzzNightly`, with the date as the seed. A difference does not fail it.
   5. **`report`**: [verification/opa-latest/report.py](verification/opa-latest/report.py) finds each difference of the
      release from the pinned version. Each difference has a **stable key**, for example:
      - `builtin:<name>` for a new builtin,
      - `conformance:<file>#<note>` for a failed conformance case,
      - `test:<class>#<test>` for another failed test,
      - `fuzz-gate:<case>` for a new, changed or gone difference of the fuzz gate.

      The script writes the line of the release in
      [verification/opa-latest/tested-versions.tsv](verification/opa-latest/tested-versions.tsv), and the page [The
      latest release of OPA](/opa-latest/). The page gives each difference with its detail and the command that shows
      it. The page is also the job summary.
   6. **`commit`**: if the record or the page changed, the step commits them to `main` as `github-actions[bot]`. Then it
      starts the workflow `site`, which publishes the page. The comment of the step explains why this cannot make a
      loop.
   7. **`verdict`**: the job fails if a difference is not in
      [verification/opa-latest/documented-differences.tsv](verification/opa-latest/documented-differences.tsv), or if a
      key of that file does not occur.

This means that the workflow **fails each day** until we've fixed or documented each difference, so we can't forget
about it. A **documented difference** has a line `<key><tab><reason>`. If it no longer occurs, the workflow fails too,
so that the list stays correct.

The easiest way to fix the differences is to give [the page](/opa-latest/) to a coding agent. See
[verification/opa-latest/README.md](verification/opa-latest/README.md).

The **artifact** `opa-latest` holds the page, the conformance report, the JUnit results, the output of the fuzz gate and
the report of the fuzz run.

You can also run the same checks **locally** against a release:

1. Download the binary of the release into a directory of your own, and examine its checksum.
2. Set `OPA_BIN` to the binary.
3. Run `./gradlew test fuzzGate -PopaVersion=<tag> --continue`.

### Update the pinned version of OPA

When the workflow `opa-latest` fails for a new release, it's time to move to that version:

1. Set `opaVersion` in `gradle.properties` to the tag of the release.
2. Set `OPA_VERSION` in `.devcontainer/Dockerfile` to the same tag. Then build the devcontainer again.
3. Run `./gradlew fetchOpa`, or set `OPA_BIN` to the new binary. The repository has no checksum of the opa binary to
   change: `fetchOpa` and the Dockerfile examine the checksum that OPA publishes with each release. The cache key of
   `.bench-tools` holds `gradle.properties`, so the GitHub Actions build gets the new binary.
4. Run `./gradlew check`. Correct rego4k for each conformance case and each test that fails.
5. Run `./gradlew fuzzGate`. Examine each new, changed and gone difference. Correct rego4k, or document the difference
   in [Divergences from OPA](/divergences/). Then run `./gradlew fuzzGate -Pupdate`.
6. Run `./gradlew benchGate`. A new release of OPA can be faster or slower.
7. Change the version in the text of `README.md`, the pages and the home page of `site`, and `HANDOFF.md`, for example
   "2538 cases (OPA v1.23.0)".
8. Remove the lines of
   [verification/opa-latest/documented-differences.tsv](verification/opa-latest/documented-differences.tsv). Each key
   there compares a release with the old pinned version. The record of the tested versions stays.
9. Add a note about the update to the status in `HANDOFF.md`: the version, and what changed for rego4k.
