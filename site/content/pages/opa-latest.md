# The latest release of OPA

Each day, the workflow `opa-latest` tests rego4k against the latest release of OPA, if it is not the pinned version. The workflow writes this page. Do not change it by hand.

The pinned version (`opaVersion` in `gradle.properties`) was OPA v1.23.0 at the time of the last run. [The latest release of OPA](/verification/#the-latest-release-of-opa) describes the checks of the workflow.

## The tested versions

The record is [verification/opa-latest/tested-versions.tsv](verification/opa-latest/tested-versions.tsv). The date is the date of the last run that gave different results. Each column of a check gives the outcome of its step.

| Version | Date | Baseline | Tests | Fuzz gate | Fuzz run | Differences | Not documented | Stale |
|---|---|---|---|---|---|---|---|---|
| v1.23.3 | 2026-12-17 | v1.23.0 | failure | success | failure | 72 | 72 | 0 |
| v1.23.2 | 2026-12-10 | v1.23.0 | success | success | success | 0 | 0 | 0 |
| v1.23.1 | 2026-12-09 | v1.23.0 | success | success | success | 0 | 0 | 0 |

## The differences of OPA v1.23.3

OPA v1.23.3 has 72 differences from OPA v1.23.0. Differences that are not documented: 72. Documented differences that do not occur: 0. The workflow fails until each difference is fixed or documented, and each documented difference occurs.

For each difference that is not documented, do these steps:
1. Run the command of the difference, with `OPA_BIN` set to the opa binary of the release.
2. Correct rego4k, so that the difference does not occur. Do not break the checks against the pinned version.
3. If the difference must stay, add a line with its key and the reason to [verification/opa-latest/documented-differences.tsv](verification/opa-latest/documented-differences.tsv). If rego4k gives a different result from OPA on purpose, also add it to [Divergences from OPA](/divergences/).

To get the opa binary of the release, run these commands. For a platform other than Linux on amd64, change `linux_amd64`.

```sh
mkdir -p build/opa-v1.23.3 && cd build/opa-v1.23.3
curl -fLO https://github.com/open-policy-agent/opa/releases/download/v1.23.3/opa_linux_amd64_static
curl -fL https://github.com/open-policy-agent/opa/releases/download/v1.23.3/opa_linux_amd64_static.sha256 | sha256sum -c
chmod +x opa_linux_amd64_static && export OPA_BIN=$PWD/opa_linux_amd64_static && cd -
```

### `step:fuzz`

**Not documented.** The step `fuzz` fails, but no test and no case fails. For example, the code does not compile. See the log of the step in the run of the workflow `opa-latest`.

### `conformance:subset/test-subset.yaml#subset/array and set duplicate elements`

**Not documented.** A conformance case fails. The case is new: the suite of OPA v1.23.0 does not have it.

```text
AssertionError: expected:   {"x": [false, false, true]} but got:   {"x": [true, true, true]}
```

```sh
./gradlew -q :builtins-stdlib-impure:opaCase -PopaVersion=v1.23.3 -Pnote='^subset/array\ and\ set\ duplicate\ elements$'
```

### `conformance:subset/test-subset.yaml#subset/array and set empty set`

**Not documented.** A conformance case fails. The case is new: the suite of OPA v1.23.0 does not have it.

```text
AssertionError: expected:   {"x": [true, true]} but got:   {"x": [false, true]}
```

```sh
./gradlew -q :builtins-stdlib-impure:opaCase -PopaVersion=v1.23.3 -Pnote='^subset/array\ and\ set\ empty\ set$'
```

### `conformance:java-regex:subset/test-subset.yaml#subset/array and set duplicate elements`

**Not documented.** A conformance case fails. The case is a case of rego4k.

```text
AssertionError: expected:   {"x": [false, false, true]} but got:   {"x": [true, true, true]}
```

```sh
./gradlew :builtins-stdlib-impure:test -PopaVersion=v1.23.3 --tests rego4k.OpaConformanceTest
```

### `conformance:java-regex:subset/test-subset.yaml#subset/array and set empty set`

**Not documented.** A conformance case fails. The case is a case of rego4k.

```text
AssertionError: expected:   {"x": [true, true]} but got:   {"x": [false, true]}
```

```sh
./gradlew :builtins-stdlib-impure:test -PopaVersion=v1.23.3 --tests rego4k.OpaConformanceTest
```

### `test:rego4k.mutations.ParseModuleMessagesTest#rego parse_module gives the message of OPA for each mutated module()`

**Not documented.** A test fails.

```text
org.opentest4j.AssertionFailedError: 36 new differences of 2404 modules ==> expected: <[]> but was: <[module:
package test

default p.q".r.f(x) := 100

p.q.r.f(x) := x if {
	x == 2
}

foo if {
	p.q.r.f(3) == 100
}

--- opa:
rego.parse_module: 2 errors occurred:
m.rego:3: rego_parse_error: non-terminated string
	default p.q".r.f(x) := 100
	           ^
m.rego:3: rego_parse_error: illegal default rule (must have a value)
	default p.q".r.f(x) := 100
	^
--- rego4k:
rego.parse_module: 1 error occurred: m.rego:3: rego_parse_error: illegal default rule (must have a value)
	default p.q".r.f(x) := 100
	^, module:
package. test

p if {
	q
}

xs := {1, 2}

q := false if {
	false
} else := xs[_]

--- opa:
rego.parse_module: 2 errors occurred:
m.rego:1: rego_parse_error: unexpected whitespace token: expected identifier
```

```sh
./gradlew :builtins-stdlib-impure:test -PopaVersion=v1.23.3 --tests rego4k.mutations.ParseModuleMessagesTest
```

### `test:rego4k.partial.OpaPartialEvaluationTest#every/every.yaml#14`

**Not documented.** A test fails.

```text
org.opentest4j.AssertionFailedError: expected: <query: [{"index":0,"terms":{"body":[{"generated":true,"index":0,"terms":[{"type":"ref","value":[{"type":"var","value":"eq"}]},{"type":"var","value":"v0"},{"type":"ref","value":[{"type":"var","value":"input"}]}]},{"index":1,"terms":[{"type":"ref","value":[{"type":"var","value":"internal"},{"type":"string","value":"member_2"}]},{"type":"var","value":"v1"},{"type":"var","value":"v0"}]}],"domain":{"type":"array","value":[{"type":"number","value":1},{"type":"number","value":2}]},"key":{"type":"var","value":"v2"},"value":{"type":"var","value":"v1"}},"with":[{"target":{"type":"ref","value":[{"type":"var","value":"input"}]},"value":{"type":"array","value":[{"type":"number","value":1},{"type":"number","value":2},{"type":"number","value":1},{"type":"number","value":0}]}}]},{"index":1,"terms":[{"type":"ref","value":[{"type":"var","value":"eq"}]},{"type":"var","value":"x"},{"type":"boolean","value":true}]}]> but was: <query: [{"index":0,"terms":[{"type":"ref","value":[{"type":"var","value":"internal"},{"type":"string","value":"member_2"}]},{"type":"number","value":1},{"type":"ref","value":[{"type":"var","value":"input"}]}]},{"index":1,"terms":[{"type":"ref","value":[{"type":"var","value":"internal"},{"type":"string","value":"member_2"}]},{"type":"number","value":2},{"type":"ref","value":[{"type":"var","value":"input"}]}]},{"index":2,"terms":[{"type":"ref","value":[{"type":"var","value":"eq"}]},{"type":"var","value":"x"},{"type":"boolean","value":true}]}]>
```

```sh
./gradlew :builtins-stdlib-impure:test -PopaVersion=v1.23.3 --tests rego4k.partial.OpaPartialEvaluationTest
```

### `test:rego4k.partial.OpaPartialEvaluationTest#subset/test-subset.yaml#14`

**Not documented.** A test fails.

```text
org.opentest4j.AssertionFailedError: expected: <query: [{"index":0,"terms":[{"type":"ref","value":[{"type":"var","value":"eq"}]},{"type":"var","value":"x"},{"type":"array","value":[{"type":"boolean","value":false},{"type":"boolean","value":false},{"type":"boolean","value":true}]}]}]> but was: <query: [{"index":0,"terms":[{"type":"ref","value":[{"type":"var","value":"eq"}]},{"type":"var","value":"x"},{"type":"array","value":[{"type":"boolean","value":true},{"type":"boolean","value":true},{"type":"boolean","value":true}]}]}]>
```

```sh
./gradlew :builtins-stdlib-impure:test -PopaVersion=v1.23.3 --tests rego4k.partial.OpaPartialEvaluationTest
```

### `test:rego4k.partial.OpaPartialEvaluationTest#subset/test-subset.yaml#15`

**Not documented.** A test fails.

```text
org.opentest4j.AssertionFailedError: expected: <query: [{"index":0,"terms":[{"type":"ref","value":[{"type":"var","value":"eq"}]},{"type":"var","value":"x"},{"type":"array","value":[{"type":"boolean","value":true},{"type":"boolean","value":true}]}]}]> but was: <query: [{"index":0,"terms":[{"type":"ref","value":[{"type":"var","value":"eq"}]},{"type":"var","value":"x"},{"type":"array","value":[{"type":"boolean","value":false},{"type":"boolean","value":true}]}]}]>
```

```sh
./gradlew :builtins-stdlib-impure:test -PopaVersion=v1.23.3 --tests rego4k.partial.OpaPartialEvaluationTest
```

### `test:rego4k.partial.OpaPartialEvaluationTest#shallow:every/every.yaml#14`

**Not documented.** A test fails.

```text
org.opentest4j.AssertionFailedError: expected: <query: [{"index":0,"terms":[{"type":"ref","value":[{"type":"var","value":"eq"}]},{"type":"ref","value":[{"type":"var","value":"data"},{"type":"string","value":"partial"},{"type":"string","value":"test"},{"type":"string","value":"p"}]},{"type":"var","value":"x"}]}]
module: {"path":[{"type":"var","value":"data"},{"type":"string","value":"partial"},{"type":"string","value":"test"}]}
  {"body":[{"index":0,"terms":{"body":[{"generated":true,"index":0,"terms":[{"type":"ref","value":[{"type":"var","value":"eq"}]},{"type":"var","value":"v0"},{"type":"ref","value":[{"type":"var","value":"input"}]}]},{"index":1,"terms":[{"type":"ref","value":[{"type":"var","value":"internal"},{"type":"string","value":"member_2"}]},{"type":"var","value":"v1"},{"type":"var","value":"v0"}]}],"domain":{"type":"array","value":[{"type":"number","value":1},{"type":"number","value":2}]},"key":{"type":"var","value":"v2"},"value":{"type":"var","value":"v1"}},"with":[{"target":{"type":"ref","value":[{"type":"var","value":"input"}]},"value":{"type":"array","value":[{"type":"number","value":1},{"type":"number","value":2},{"type":"number","value":1},{"type":"number","value":0}]}}]}],"head":{"name":"p","ref":[{"type":"var","value":"p"}],"value":{"type":"boolean","value":true}}}> but was: <query: [{"index":0,"terms":[{"type":"ref","value":[{"type":"var","value":"eq"}]},{"type":"ref","value":[{"type":"var","value":"data"},{"type":"string","value":"partial"},{"type":"string","value":"test"},{"type":"string","value":"p"}]},{"type":"var","value":"x"}]}]
module: {"path":[{"type":"var","value":"data"},{"type":"string","value":"partial"},{"type":"string","value":"test"}]}
  {"body":[{"index":0,"terms":[{"type":"ref","value":[{"type":"var","value":"eq"}]},{"type":"var","value":"v0"},{"type":"ref","value":[{"type":"var","value":"input"}]}]},{"index":1,"terms":[{"type":"ref","value":[{"type":"var","value":"internal"},{"type":"string","value":"member_2"}]},{"type":"number","value":1},{"type":"var","value":"v0"}]},{"index":2,"terms":[{"type":"ref","value":[{"type":"var","value":"eq"}]},{"type":"var","value":"v1"},{"type":"ref","value":[{"type":"var","value":"input"}]}]},{"index":3,"terms":[{"type":"ref","value":[{"type":"var","value":"internal"},{"type":"string","value":"member_2"}]},{"type":"number","value":2},{"type":"var","value":"v1"}]}],"head":{"name":"p","ref":[{"type":"var","value":"p"}],"value":{"type":"boolean","value":true}}}>
```

```sh
./gradlew :builtins-stdlib-impure:test -PopaVersion=v1.23.3 --tests rego4k.partial.OpaPartialEvaluationTest
```

### `test:rego4k.partial.OpaPartialEvaluationTest#shallow:subset/test-subset.yaml#14`

**Not documented.** A test fails.

```text
org.opentest4j.AssertionFailedError: expected: <query: [{"index":0,"terms":[{"type":"ref","value":[{"type":"var","value":"eq"}]},{"type":"var","value":"x"},{"type":"array","value":[{"type":"boolean","value":false},{"type":"boolean","value":false},{"type":"boolean","value":true}]}]}]> but was: <query: [{"index":0,"terms":[{"type":"ref","value":[{"type":"var","value":"eq"}]},{"type":"var","value":"x"},{"type":"array","value":[{"type":"boolean","value":true},{"type":"boolean","value":true},{"type":"boolean","value":true}]}]}]>
```

```sh
./gradlew :builtins-stdlib-impure:test -PopaVersion=v1.23.3 --tests rego4k.partial.OpaPartialEvaluationTest
```

### `test:rego4k.partial.OpaPartialEvaluationTest#shallow:subset/test-subset.yaml#15`

**Not documented.** A test fails.

```text
org.opentest4j.AssertionFailedError: expected: <query: [{"index":0,"terms":[{"type":"ref","value":[{"type":"var","value":"eq"}]},{"type":"var","value":"x"},{"type":"array","value":[{"type":"boolean","value":true},{"type":"boolean","value":true}]}]}]> but was: <query: [{"index":0,"terms":[{"type":"ref","value":[{"type":"var","value":"eq"}]},{"type":"var","value":"x"},{"type":"array","value":[{"type":"boolean","value":false},{"type":"boolean","value":true}]}]}]>
```

```sh
./gradlew :builtins-stdlib-impure:test -PopaVersion=v1.23.3 --tests rego4k.partial.OpaPartialEvaluationTest
```

### `test:rego4k.tracers.OpaExplanationTest#subset/test-subset.yaml#14`

**Not documented.** A test fails.

```text
org.opentest4j.AssertionFailedError: expected: <query:1           Enter data.test.p = x
query:1           | Eval data.test.p = x
query:1           | Index data.test.p (matched 1 rule)
test-0.rego:3     | Enter data.test.p
test-0.rego:4     | | Eval object.subset(["read", "read"], {"delete", "read"}, __local0__)
test-0.rego:5     | | Eval object.subset([1, 1.0], {1, 2}, __local1__)
test-0.rego:6     | | Eval object.subset([1, 2, 1], {1, 2}, __local2__)
test-0.rego:3     | | Exit data.test.p
query:1           | Exit data.test.p = x
query:1           Redo data.test.p = x
query:1           | Redo data.test.p = x
test-0.rego:3     | Redo data.test.p
test-0.rego:6     | | Redo object.subset([1, 2, 1], {1, 2}, __local2__)
test-0.rego:5     | | Redo object.subset([1, 1.0], {1, 2}, __local1__)
test-0.rego:4     | | Redo object.subset(["read", "read"], {"delete", "read"}, __local0__)> but was: <query:1           Enter data.test.p = x
query:1           | Eval data.test.p = x
query:1           | Index data.test.p (matched 1 rule)
test-0.rego:3     | Enter data.test.p
test-0.rego:4     | | Eval object.subset(["read", "read"], {"delete", "read"}, __local0__)
test-0.rego:5     | | Eval object.subset([1, 1.0], {1, 2}, __local1__)
test-0.rego:6     | | Eval object.subset([1, 2, 1], {1, 2}, __local2__)
test-0.rego:3     | | Eval __local3__ = [__local0__, __local1__, __local2__]
test-0.rego:3     | | Exit data.test.p
query:1           | Exit data.test.p = x
query:1           Redo data.test.p = x
query:1           | Redo data.test.p = x
test-0.rego:3     | Redo data.test.p
test-0.rego:3     | | Redo __local3__ = [__local0__, __local1__, __local2__]
test-0.rego:6     | | Redo object.subset([1, 2, 1], {1, 2}, __local2__)
test-0.rego:5     | | Redo object.subset([1, 1.0], {1, 2}, __local1__)
test-0.rego:4     | | Redo object.subset(["read", "read"], {"delete", "read"}, __local0__)>
```

```sh
./gradlew :builtins-stdlib-impure:test -PopaVersion=v1.23.3 --tests rego4k.tracers.OpaExplanationTest
```

### `test:rego4k.tracers.OpaExplanationTest#subset/test-subset.yaml#15`

**Not documented.** A test fails.

```text
org.opentest4j.AssertionFailedError: expected: <query:1           Enter data.test.p = x
query:1           | Eval data.test.p = x
query:1           | Index data.test.p (matched 1 rule)
test-0.rego:3     | Enter data.test.p
test-0.rego:4     | | Eval object.subset([], set(), __local0__)
test-0.rego:5     | | Eval object.subset([1], set(), __local1__)
test-0.rego:3     | | Exit data.test.p
query:1           | Exit data.test.p = x
query:1           Redo data.test.p = x
query:1           | Redo data.test.p = x
test-0.rego:3     | Redo data.test.p
test-0.rego:5     | | Redo object.subset([1], set(), __local1__)
test-0.rego:4     | | Redo object.subset([], set(), __local0__)> but was: <query:1           Enter data.test.p = x
query:1           | Eval data.test.p = x
query:1           | Index data.test.p (matched 1 rule)
test-0.rego:3     | Enter data.test.p
test-0.rego:4     | | Eval object.subset([], set(), __local0__)
test-0.rego:5     | | Eval object.subset([1], set(), __local1__)
test-0.rego:3     | | Eval __local2__ = [__local0__, __local1__]
test-0.rego:3     | | Exit data.test.p
query:1           | Exit data.test.p = x
query:1           Redo data.test.p = x
query:1           | Redo data.test.p = x
test-0.rego:3     | Redo data.test.p
test-0.rego:3     | | Redo __local2__ = [__local0__, __local1__]
test-0.rego:5     | | Redo object.subset([1], set(), __local1__)
test-0.rego:4     | | Redo object.subset([], set(), __local0__)>
```

```sh
./gradlew :builtins-stdlib-impure:test -PopaVersion=v1.23.3 --tests rego4k.tracers.OpaExplanationTest
```

### `fuzz-gate:g1-1018/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-1018/partial	VALUES	bae710402091   (g1-1018/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=1018)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=1018
```

### `fuzz-gate:g1-1179/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-1179/partial	VALUES	2da560e4818f   (g1-1179/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=1179)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=1179
```

### `fuzz-gate:g1-1235/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-1235/partial	VALUES	59ba3c4757b7   (g1-1235/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=1235)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=1235
```

### `fuzz-gate:g1-124/forms`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-124/forms	VALUES	b8ac303d736d   (g1-124/forms: ./gradlew fuzz -Ptargets=partial/forms -Pseed=1 -Pcase=124)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=124
```

### `fuzz-gate:g1-1398/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-1398/partial	VALUES	55fd701925ed   (g1-1398/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=1398)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=1398
```

### `fuzz-gate:g1-1493/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-1493/partial	VALUES	3657202d0d72   (g1-1493/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=1493)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=1493
```

### `fuzz-gate:g1-1535/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-1535/partial	VALUES	24bdf774fe22   (g1-1535/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=1535)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=1535
```

### `fuzz-gate:g1-1538/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-1538/partial	VALUES	fbce95677ab2   (g1-1538/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=1538)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=1538
```

### `fuzz-gate:g1-1725/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-1725/partial	VALUES	cca7ed7518ad   (g1-1725/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=1725)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=1725
```

### `fuzz-gate:g1-1726/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-1726/partial	VALUES	ea295b2d8cd4   (g1-1726/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=1726)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=1726
```

### `fuzz-gate:g1-1759/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-1759/partial	VALUES	47fbfc343d8d   (g1-1759/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=1759)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=1759
```

### `fuzz-gate:g1-1916/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-1916/partial	VALUES	0e25a90133a6   (g1-1916/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=1916)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=1916
```

### `fuzz-gate:g1-1942/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-1942/partial	VALUES	b81db3ca276d   (g1-1942/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=1942)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=1942
```

### `fuzz-gate:g1-20/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-20/partial	VALUES	a2e8e1462d25   (g1-20/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=20)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=20
```

### `fuzz-gate:g1-2041/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-2041/partial	VALUES	3a7898f98b95   (g1-2041/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=2041)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=2041
```

### `fuzz-gate:g1-2224/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-2224/partial	VALUES	99dc178bf2bf   (g1-2224/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=2224)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=2224
```

### `fuzz-gate:g1-2462/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-2462/partial	VALUES	3be96b6cd910   (g1-2462/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=2462)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=2462
```

### `fuzz-gate:g1-2532/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-2532/partial	VALUES	f3dff1870293   (g1-2532/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=2532)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=2532
```

### `fuzz-gate:g1-258/forms`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-258/forms	VALUES	e38ee4c3d40e   (g1-258/forms: ./gradlew fuzz -Ptargets=partial/forms -Pseed=1 -Pcase=258)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=258
```

### `fuzz-gate:g1-2847/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-2847/partial	VALUES	d8c08581b538   (g1-2847/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=2847)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=2847
```

### `fuzz-gate:g1-2941/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-2941/partial	VALUES	97028347c81e   (g1-2941/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=2941)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=2941
```

### `fuzz-gate:g1-2968/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-2968/partial	VALUES	d24a7244a18c   (g1-2968/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=2968)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=2968
```

### `fuzz-gate:g1-316/forms`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-316/forms	VALUES	2dfa077a0afa   (g1-316/forms: ./gradlew fuzz -Ptargets=partial/forms -Pseed=1 -Pcase=316)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=316
```

### `fuzz-gate:g1-321/forms`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-321/forms	VALUES	6097416b1ff3   (g1-321/forms: ./gradlew fuzz -Ptargets=partial/forms -Pseed=1 -Pcase=321)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=321
```

### `fuzz-gate:g1-3211/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-3211/partial	VALUES	47d6fbd0327e   (g1-3211/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=3211)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=3211
```

### `fuzz-gate:g1-3216/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-3216/partial	VALUES	b517303e1004   (g1-3216/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=3216)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=3216
```

### `fuzz-gate:g1-3226/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-3226/partial	VALUES	8c3e8dbe93dc   (g1-3226/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=3226)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=3226
```

### `fuzz-gate:g1-3228/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-3228/partial	VALUES	5cc04d1944a2   (g1-3228/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=3228)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=3228
```

### `fuzz-gate:g1-3256/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-3256/partial	VALUES	3a45626a13fd   (g1-3256/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=3256)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=3256
```

### `fuzz-gate:g1-331/forms`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-331/forms	VALUES	2db71ddcbf1b   (g1-331/forms: ./gradlew fuzz -Ptargets=partial/forms -Pseed=1 -Pcase=331)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=331
```

### `fuzz-gate:g1-339/forms`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-339/forms	VALUES	543266b16732   (g1-339/forms: ./gradlew fuzz -Ptargets=partial/forms -Pseed=1 -Pcase=339)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=339
```

### `fuzz-gate:g1-339/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-339/partial	VALUES	543266b16732   (g1-339/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=339)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=339
```

### `fuzz-gate:g1-3418/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-3418/partial	VALUES	fb96899b4c85   (g1-3418/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=3418)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=3418
```

### `fuzz-gate:g1-3558/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-3558/partial	VALUES	be448e31f394   (g1-3558/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=3558)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=3558
```

### `fuzz-gate:g1-357/forms`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-357/forms	VALUES	d3404d21d05c   (g1-357/forms: ./gradlew fuzz -Ptargets=partial/forms -Pseed=1 -Pcase=357)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=357
```

### `fuzz-gate:g1-357/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-357/partial	VALUES	d3404d21d05c   (g1-357/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=357)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=357
```

### `fuzz-gate:g1-3604/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-3604/partial	VALUES	e607063ebdf4   (g1-3604/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=3604)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=3604
```

### `fuzz-gate:g1-3765/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-3765/partial	VALUES	d23978898e3c   (g1-3765/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=3765)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=3765
```

### `fuzz-gate:g1-3861/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-3861/partial	VALUES	46c98f64b361   (g1-3861/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=3861)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=3861
```

### `fuzz-gate:g1-3868/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-3868/partial	VALUES	968ef2b6768b   (g1-3868/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=3868)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=3868
```

### `fuzz-gate:g1-3882/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-3882/partial	VALUES	31d672cc70cc   (g1-3882/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=3882)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=3882
```

### `fuzz-gate:g1-3904/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-3904/partial	VALUES	c4eff76880e8   (g1-3904/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=3904)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=3904
```

### `fuzz-gate:g1-410/forms`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-410/forms	VALUES	14400064bf75   (g1-410/forms: ./gradlew fuzz -Ptargets=partial/forms -Pseed=1 -Pcase=410)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=410
```

### `fuzz-gate:g1-470/forms`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-470/forms	VALUES	c519601fda31   (g1-470/forms: ./gradlew fuzz -Ptargets=partial/forms -Pseed=1 -Pcase=470)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=470
```

### `fuzz-gate:g1-470/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-470/partial	VALUES	c519601fda31   (g1-470/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=470)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=470
```

### `fuzz-gate:g1-559/forms`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-559/forms	VALUES	9e4fe2762b0e   (g1-559/forms: ./gradlew fuzz -Ptargets=partial/forms -Pseed=1 -Pcase=559)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=559
```

### `fuzz-gate:g1-618/forms`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-618/forms	VALUES	8ae4c95a04e5   (g1-618/forms: ./gradlew fuzz -Ptargets=partial/forms -Pseed=1 -Pcase=618)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=618
```

### `fuzz-gate:g1-618/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-618/partial	VALUES	8ae4c95a04e5   (g1-618/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=618)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=618
```

### `fuzz-gate:g1-622/forms`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-622/forms	VALUES	1264c724c430   (g1-622/forms: ./gradlew fuzz -Ptargets=partial/forms -Pseed=1 -Pcase=622)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=622
```

### `fuzz-gate:g1-632/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-632/partial	VALUES	e18c0903af34   (g1-632/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=632)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=632
```

### `fuzz-gate:g1-82/forms`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-82/forms	VALUES	7f0a00070e29   (g1-82/forms: ./gradlew fuzz -Ptargets=partial/forms -Pseed=1 -Pcase=82)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=82
```

### `fuzz-gate:g1-83/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-83/partial	VALUES	f11f69c74c8a   (g1-83/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=83)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=83
```

### `fuzz-gate:g1-835/forms`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-835/forms	VALUES	e827765f3491   (g1-835/forms: ./gradlew fuzz -Ptargets=partial/forms -Pseed=1 -Pcase=835)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=835
```

### `fuzz-gate:g1-887/forms`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-887/forms	VALUES	468170bab11a   (g1-887/forms: ./gradlew fuzz -Ptargets=partial/forms -Pseed=1 -Pcase=887)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=887
```

### `fuzz-gate:g1-887/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-887/partial	VALUES	468170bab11a   (g1-887/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=887)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=887
```

### `fuzz-gate:g1-959/forms`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-959/forms	VALUES	ecbedd4fe3e5   (g1-959/forms: ./gradlew fuzz -Ptargets=partial/forms -Pseed=1 -Pcase=959)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=959
```

### `fuzz-gate:g1-959/partial`

**Not documented.** The fuzz gate finds a new difference from OPA.

```text
g1-959/partial	VALUES	ecbedd4fe3e5   (g1-959/partial: ./gradlew fuzz -Ptargets=opa/programs -Pseed=1 -Pcase=959)
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=959
```

### `fuzz-gate:g1-3504/partial`

**Not documented.** A known difference of the fuzz gate is gone. It occurs with OPA v1.23.0.

```text
g1-3504/partial	VALUES	08f3c64ea056
```

```sh
./gradlew fuzz -PopaVersion=v1.23.3 -Pseed=1 -Pcase=3504
```

## The fuzz run

The fuzz run (`fuzzNightly`) uses the date as its seed. Thus its differences have no stable key, and they do not fail the workflow. The job log gives their number. Examine them in the artifact `opa-latest` of the run. A difference can also occur with OPA v1.23.0.
