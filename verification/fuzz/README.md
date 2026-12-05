# Fuzz: properties of rego4k on generated cases

The fuzzer makes many cases from a seed, and examines a property of rego4k on each case. A property and its cases are
a **target**. For example, the target `opa/programs` makes generated programs, and its property is "rego4k gives the
result of native OPA". The target `shaking/unreachable-code` has the property "a change to code that the entrypoint
cannot reach does not change the shaken bundle". The fuzzer gives each target the parts that a long run needs: many
threads, a time limit for each case, the shrinker, the findings with a command that reproduces them, the gate, and a
report in Markdown. Thus a new target is one class and one line.

```sh
./gradlew fuzz -Pcount=10000                               # the indexes 0 to 9999 of seed 1, for each target
./gradlew fuzz -Ptargets=shaking -Pseed=7 -Pcount=10000    # only the targets whose name has a match of the regex
./gradlew fuzz -Ptargets=partial/soundness -Pseed=7 -Pcase=42   # one index again, with each reproduction
./gradlew fuzz -Pseconds=60                                # each target for 60 s
./gradlew fuzz -Pslow                                      # also the regex patterns that take exponential time
./gradlew fuzzGate                                         # the gate of each commit
./gradlew fuzzNightly                                      # the nightly run
```

The fuzzer needs the `opa` binary of the same version as the conformance suite (`opaVersion` in `gradle.properties`).
It uses `OPA_BIN` if it is set. If not, it uses `.bench-tools/opa`. To download the binary, run `./gradlew fetchOpa`.
`./gradlew check` does not run the fuzzer, but it runs the tests of the fuzzer itself.

## Why fuzzing

The conformance suite gives a fixed list of cases. Each case examines one feature with a small policy.
Some bugs occur only when two features meet, for example:
- a composite with a ref that binds a var (`y := [a[x], x]`),
- two `with` modifiers on overlapping paths (`with data.a.b as 1 with data.a as {}`),
- a call of a user function with an output argument in a query (`data.example.g(2, 3, z)`).

The number of such combinations is too large for a list of cases. But OPA can give the correct result for each one, and
some properties need no oracle at all. Thus the fuzzer makes random combinations and examines them.

## The targets

`Targets.kt` registers each target. The name of a target starts with the part of rego4k that it examines.

| target | property | gate |
|---|---|---|
| `opa/programs` | rego4k gives the result of OPA on a generated program and its transformations (see [Generated programs](#generated-programs-opaprograms)). | 4500 programs |
| `opa/programs-in-opa-eval` | the same, with `opa eval` for each case, also where `opa/programs` uses `opa run --server`. | no |
| `opa/index` | rego4k gives the result of OPA on programs for the rule index (see [The rule index](#the-rule-index-opaindex)). | no |
| `opa/suite` | rego4k gives the result of OPA on the mutated cases of the conformance suite (see [The suite](#the-suite-opasuite)). | no |
| `shaking/results` | the query has the same result on the shaken bundle, with only its builtins, as on the whole bundle. | 1500 programs |
| `shaking/results-in-opa` | the query has the same result in OPA on the shaken bundle as on the whole bundle. | 300 programs |
| `shaking/unreachable-code` | a change to rules and data that the entrypoint cannot reach does not change the bytes, the hash or the builtins of the shaken bundle. | 1500 programs |
| `shaking/many-entrypoints` | a second shake changes nothing, the order of the entrypoints changes nothing, and a shake for two entrypoints gives each one the result of its own shake. | 500 programs |
| `partial/soundness` | the residual queries and the support modules give the result of a normal evaluation, when the unknowns have their values. | 1500 programs |
| `partial/forms` | rego4k gives the residual queries of `opa eval --partial`, with random unknowns and options. | 1000 programs |
| `signing/tampering` | a signed decision verifies before a tamper, and after a change to the payload, the signature, a digest or the certificate chain the verifier rejects it or gives the same decision, never a different one. | 60 decisions |
| `bundles/reading` | `BundleArchive.read` and `Bundle.read` read a hostile `.tar.gz` without a crash and with bounded memory, and a clean bundle has the same acceptance as `opa build`. | 150 archives |
| `budget/limits` | a pathological query (a square iteration over the input, or a builtin that makes a large value from small arguments) stops with `eval_cancel_error` within the steps of the budget. | 120 queries |
| `threads/results` | one prepared query gives the same result on many threads as on one thread, and the shared cache never returns the policy of another key. | 60 programs |
| `rest/opa` | rego4k's REST API never gives a server error for a request that OPA answers with a client error, and copies OPA's error body shape. | 100 requests |
| `formatter/opa-fmt` | the formatter gives the text of `opa fmt`, byte for byte, and a second format agrees with `opa fmt` (see [The formatter](#the-formatter-formatteropa-fmt)). | no |
| `x509/damaged` | the X.509 parser does not crash on a damaged certificate, and its certificate parsers accept the same inputs as OPA (see [The X.509 parser](#the-x509-parser-x509damaged)). | 1000 certificates |

### Tree shaking

The targets of tree shaking put the query of a generated program in the rule `data.p.q` (the transformation `in-rule`),
and make a bundle of the modules and the base data. The entrypoint `p/q` reaches all that the query uses.

`shaking/unreachable-code` must not use the code of tree shaking to find the unreachable code. It finds it by the names
in the text of the program: the generated rules are `r0`, `r1`, ..., and a rule is reachable only if the text of the
query or of a reachable rule has its name. The text can name more rules than the query reaches, but never fewer. Each
rule that the text does not name becomes a constant, and each module gets an import, a comment, a `# METADATA` block and
two functions. A new module and a new document of base data come too.

### Partial evaluation

`partial/soundness` and `partial/forms` give each program random unknowns: the input, a member of the input, `data.d`,
a document below it, or `data.p.base`, one or two of them. Half of the programs have the default options. The others
have `--disable-inlining` of a rule, `--shallow-inlining` or `--nondeterminstic-builtins` (`PartialOptions`).

`partial/soundness` needs no oracle. It writes the residual queries and the support modules as Rego text
(`partial/ResidualText.kt`), and evaluates them with the values of the unknowns. The text has OPA's form, for example
`internal.template_string`, so the engine of the residual queries has these functions, and no type checker
(`partial/ResidualEngine.kt`): a residual query can have a type error in an expression that is never true. rego4k
copies the residual queries of OPA, even when OPA loses the meaning of the query. Thus each finding says whether OPA gives
the same residual queries. A finding with "OPA gives other residual queries" is a fault of rego4k. A finding with "OPA
gives the same residual queries" is a fault of OPA that rego4k copies.

### Cases that a target skips

A case that cannot show whether the property holds is skipped, and the report gives the share of each reason. Thus a
target cannot pass because it skips its cases. These are the reasons:
- The program does not compile, or OPA cannot run it (see [Comparison](#comparison)).
- The normal evaluation gives an error, for example a conflict. A partial evaluation of such a query has no meaning.
- The query calls `rego.metadata.rule()`. A query and a rule give different results for it.
- Rego text cannot have the residual queries: a string with bytes that are not UTF-8, or a support rule whose name is a keyword.
- A target of OPA skips a case with `print`, a nondeterministic builtin or a time-out of OPA only where OPA cannot run it.
  The generator never calls `http.send`, `rand.intn`, `time.now_ns` and the other builtins of [Builtins](#builtins) that
  depend on the clock or on randomness.

Each engine of a target has a budget of 200000 steps (`engines/Rego.kt`). Some programs take exponential time in OPA
too, for example the partial evaluation of `every` over an object with 6 members took 6.8 s and gave 268 MB in OPA 1.23.0.

## Add a target

A target is a class that implements `Target` (in `targets/`), and one line in `targets` of `Targets.kt`:

```kotlin
class NoCrash(private val programs: Programs) : PolicyTarget {
    override val name = "compiler/no-crash"
    override val code = listOf("rego4k.compiler")
    override val gateCount = 500

    // The same seed and index give the same cases.
    override fun cases(seed: Long, index: Int) = listOf(PolicyCase.of("g$seed-$index/no-crash", programs.program(seed, index)))

    override fun examiner() = Examiner<PolicyCase> { case ->
        rego.compile(...)
        Verdict.Holds
    }
}
```

- `cases` makes the cases of an index from the seed. The names of the cases of all the targets must be different, for
  example with a suffix of the target. A target of a fixed set of cases sets `seeded` to false, and gives no case after
  the last index.
- `examiner` makes the examiner of one thread. It can hold a resource, for example a server of OPA, and close it.
- The examiner gives a `Verdict`: `Holds`, `Skipped` with a reason without names or values, or a `Broken` with the kind,
  the signature, the outcomes that the gate hashes, the reproduction as YAML, and the key of the finding. An exception and
  a case that takes more than 30 s are a `Fault`. The fuzzer makes them, with the stack of the thread.
- `smaller` gives the forms of a case with one part removed. A `PolicyTarget` gets the forms of the generated program.
- `code` names the packages that the target examines. A soak run with only this target mutates only these packages.

Then run the target, for example with `./gradlew fuzz -Ptargets=compiler/no-crash -Pcount=10000`, and add its differences to
the gate with `./gradlew fuzzGate -Pupdate`. A target that needs another module adds it to the dependencies of this module.

`TargetsTest` examines each target: the same seed gives the same cases, the names of the cases are different, and a
target does not skip half of its cases. `RoundTest` examines the fuzzer with `BuggySort`, a target with deliberate bugs.

## The runs

| run | command | cases | when |
|---|---|---|---|
| the gate | `./gradlew fuzzGate` | the first `gateCount` indexes of seed 1, for each target | each commit (pre-commit hook), each push |
| the nightly run | `./gradlew fuzzNightly` | 50000 indexes of the seed of the day, for each target | each night |
| a run by hand | `./gradlew fuzz -Ptargets=... -Pseed=... -Pcount=...` | the indexes that you give | when you need it |
| the soak run | `just soak 48`, or `just soak-focus 24 'partial\|shaking'` | a new seed in each round, for some hours | by hand, on a machine with no other work |

The seed of index N is (`seed`, N). Thus `-Pseed=S -Pcase=N` makes the same cases again, and the reproductions are not in
the repository. The soak run is in `verification/soak` (see its README).

## Findings and reports

The fuzzer groups the broken cases of a target by their signature, and shrinks the 4 smallest cases of each group. The
shrinker takes the first smaller form that breaks the property with the same signature, for at most 1000 forms. A
shrunk case has a key. Two cases with the same key probably have the same cause, and they are one finding. A finding
with the key of a known difference of the gate is not new.

Each run writes its records and `report.md` to its directory, for example `build/fuzz/`:
- `report.md`: the summary (the commit, the versions of OPA and of the JDK, the machine and the time), the problems, a
  table of the targets with their cases and their skipped shares, and the 30 findings that came most often.
- `findings/<id>.yaml`: the smallest reproduction of each finding. A policy case has the format of the conformance suite.
- `findings.tsv` and `rounds.tsv`: the findings and the rounds.

To turn a finding into a regression test, do these steps:
1. Run the command of the finding, for example `./gradlew fuzz -Ptargets=partial/soundness -Pseed=7 -Pcase=42`.
2. Copy the shrunk case into a YAML file of `modules/builtins/stdlib-impure/src/test/kotlin/rego4k/cases/`, or into a
   test of the module, with the expected result. A finding of OPA gives the result of OPA as `want_result`.
3. Correct rego4k, and run `./gradlew fuzzGate`. If a known difference is gone, run `./gradlew fuzzGate -Pupdate`.

`verification/reports/` has the reports of the long runs (see its README).

## The fuzz gate

`./gradlew fuzzGate` examines the first indexes of seed 1 of each target (`gateCount`), and compares the broken cases with
`known-differences.txt`. With `opa/programs`, 4500 generated programs, it has about 41000 cases. It took 58 s at a load of
14 on 2026-12-05. The pre-commit hook (`.githooks/pre-commit`) runs it in the devcontainer,
together with `./gradlew check`.

Each line of `known-differences.txt` has the case, the kind of the difference and a digest of the outcomes of both
engines. The digest holds what the comparison compares: the solutions, the error code and the message of a builtin
error. Thus the gate also sees a known difference whose values or error change.
- A new difference fails the gate. It is a regression.
- A known difference with a different kind or digest fails the gate. Examine it: the change can be a regression.
- A known difference that is gone also fails the gate. If a fix removed it, do these steps:
  1. Add a regression case to `modules/builtins/stdlib-impure/src/test/kotlin/rego4k/cases/`, with the result of OPA.
  2. Run `./gradlew fuzzGate -Pupdate` to write `known-differences.txt` again.
  3. Commit the fix, the case and the new list together. The list must only get shorter.
- If a change to the generator or to the comparison changes the cases, run `./gradlew fuzzGate -Pupdate`, and examine the new list.

On 2026-12-04, the transformation `partial` added 4500 cases to the gate. 401 of them (8.9%) were different from
`opa eval --partial`. After the analysis, 16 of them are different. The page
[Divergences from OPA](https://rego4k.dev/divergences/#partial-evaluation) gives the reason for each one.

The gate is deterministic: the same code gives the same list. A run of rego4k that takes more than 5 s can make the
gate fail on a slow machine. The pools of the gate do not have the regex patterns of `-Pslow` for this reason.

The fuzzer flag `--gate=FILE` runs the gate (`rounds/Gate.kt`). The mutation testing runs the gate of each target as a
JUnit test (`FuzzGateTest` in `verification/mutation`). See [Mutation testing](https://rego4k.dev/verification/#mutation-testing).

## The nightly run

`./gradlew fuzzNightly` runs 50000 indexes of each target with a new seed each day: the date, for example 20261130.
Thus it finds differences that the fixed seed of the gate does not find. Run it from a schedule, for example each night,
and examine `build/fuzz-nightly/report.md`. It does not fail for a difference. To run the programs of an earlier
night again, give its seed: `./gradlew fuzzNightly -Pseed=20261130`. To examine one index of the night, use
`./gradlew fuzz -Ptargets=<target> -Pseed=20261130 -Pcase=N`.

## Another version of OPA

`known-differences.txt` belongs to the pinned version of OPA (`opaVersion` in `gradle.properties`). The workflow
`opa-latest` (see [The latest release of OPA](https://rego4k.dev/verification/#the-latest-release-of-opa)) runs the gate and `fuzzNightly` with
`OPA_BIN` set to the binary of the latest release of OPA. Then the gate compares the differences of that release with
the list of the pinned version:
- A known difference does not fail the gate.
- A new difference shows that rego4k is not compatible with the release.
- A gone difference shows that the release changed a behaviour that rego4k does not copy, for example a fault of OPA.
- If the release adds a builtin, the generator also calls it (see [Builtins](#builtins)). Thus the programs of the
  gate change, and many differences can be new or gone. Examine them, and run `./gradlew fuzzGate -Pupdate`.

To run the gate against a different binary locally, set `OPA_BIN`, and give its version:
`./gradlew fuzzGate -PopaVersion=<tag>`.

## The programs of the targets

### Generated programs (`opa/programs`)

`Generator.kt` makes a random program from a grammar of the core language. A program has these parts:
- The rules `r0`, `r1`, ... in the packages `p`, `lib.util` and `lib.helpers`, with one module for each package.
  A module imports some of the other packages, with or without an alias (`import data.lib.util as l_util`).
  A rule can call a function or use a rule of another package, by its import or by its full ref.
- A query.
- Random base data below `data.d`, and below `data.p.base`. Thus the package `p` has both rules and base data.
- A random input. It is mostly an object, but it can also be absent, `null`, an array or a scalar.

The grammar prefers the parts of Rego where the compiler must find an order or examine safety:
- refs with unbound vars, in composites and in patterns,
- calls with an output argument, to builtins and to user functions,
- `some ... in`, `every`, comprehensions and `not`,
- chains of `with` modifiers on `input`, `data`, builtins and functions, also functions of another package,
- `x in xs` and `k, x in xs` as expressions,
- collections that look like a comprehension with an operator in its head, for example `[x & y | z]` and
  `{"a": n + 1 == y | z}`. OPA reads the head of a comprehension as a term without operators. Thus after an
  operator, the brackets hold a collection, and `|` is a set union. The operands of `|` are sets, so that OPA can
  compile the program. `[x | y | z]` is a comprehension with the body `y | z`. In 5000 programs of seed 1,
  430 programs (8.6%) have such a collection.
- `print` (rarely),
- `else`, `default`, ref heads, partial rules and functions with patterns.

The generator makes programs that OPA can compile, because a program with a compile error examines only the checks of
the compiler. These rules make this possible:
- The generator knows the type of each term (`rego4k.types`). An argument of a builtin or of a function has the type
  that the function declares. A ref selects a value of the base data or of the input whose type fits (`values/Fits.kt`).
- A term uses only the vars that an expression of its body binds (`Scope.kt`). The value of a `with` modifier and a
  negated expression use only the vars of the other expressions.
- A later expression uses each var that `some` or `every` declares.

With a probability of 0.2% (`Generator.FAULT`), a term breaks these rules on purpose. Thus some programs have a compile error.
The fuzzer prints the share of each outcome of OPA. For 1000 programs of seed 1 (5709 cases), OPA gives solutions for
37.0% of the cases and no solution for 45.9%. A compile error occurs in 10.2% (`rego_type_error` 5.6%,
`rego_unsafe_var_error` 3.5%, others 1.1%). An error at evaluation time occurs in 6.9%, mostly builtin errors in the
transformation `strict`. The old generator, without types, gave solutions for 2.9% of the cases and a compile error for 85.2%.

#### Builtins

The generator calls the builtins of `opa capabilities --current` (`builtins/Capabilities.kt`), with the argument types
and the result type that OPA declares. Thus it also calls the builtins that rego4k does not have.
`Capabilities.kt` excludes these builtins, with the reason for each one:
- `http.send` and `net.lookup_ip_addr` need the network.
- `time.now_ns` and `crypto.x509.parse_and_verify_certificates*` depend on the clock.
- `rand.intn` and `uuid.rfc4122` give random results. `opa.runtime` depends on the OPA process.
- `assign` and `eq` are the calls of `:=` and `=`. `internal.*` are calls that only the compiler makes.
- `print`: the generator makes `print` expressions itself (see the list above).

OPA rejects a deprecated builtin in a module. Thus a call uses a deprecated builtin only rarely.
OPA has 207 builtins. In 10000 programs of seed 1, the generator calls each of the 191 builtins that it can call, and 186 of them in a
program that gives solutions. The operator `equal` occurs only as `==`.

A random string is rarely a valid regex, JWT or JSON patch. Thus `builtins/arguments.txt` has good arguments for some
builtins, for example a certificate for `crypto.x509.parse_certificates`. The generator uses one of them for about half of these arguments.
The modules for `rego.parse_module` have the forms where the parser of rego4k was different from OPA's parser: keywords as
names, `k, v in xs` in a rule value, and parse errors such as an illegal token, a missing package and an unexpected token.
The fuzzer compares the messages of these errors, with the line of the source and the `^` below the error.

#### Adversarial values

Most values are simple (the numbers 0 to 3 and the strings `"a"`, `"b"`, `"p"` and `"q"`), so that refs and comparisons
often succeed. 30% of the values come from pools of values that engines often get wrong (`values/Literals.kt`):
- numbers such as `1.0`, `1e2`, `-0`, `0.1`, `1e400`, `5e-324` and `12345678901234567890123`,
- strings with Unicode (`"é"`, `"e\u0301"`, `"😀"`, `"ß"`, `"Σ"`, `"İ"`), escapes, control characters, `<>&` and U+2028,
- strings in three forms: plain, with an escape for each character that is not ASCII, and raw,
- the same pools for the keys of the base data and of the input.

The generator also makes template strings (`$"a{x}"`) and objects with keys of each type, for example `{1: 2, 1.0: 3, [1]: 4}`.
A Go string can hold bytes that are not UTF-8. Thus 10% of the calls that can give a string are `hex.decode` of 1 to
3 random bytes, for example `hex.decode("ff41")`. The bytes are often not UTF-8. A separate random source makes these
strings, so the other terms of a program are the same as without them.
The input and the base data are JSON, because the OPA API accepts only JSON. Thus a set occurs only in a term,
for example in `with input as {1}`.

rego4k evaluates the regex builtins with `Re2Engine` (`modules/builtins/re2`), the RE2 engine of OPA. The
differences of `java.util.regex` from RE2 are known (see the README of `modules/builtins/re2`), so the fuzzer does not
examine them.

`builtins/arguments.txt` has regex and glob patterns where RE2 and other engines differ, for example `\v`, `[[:alpha:]]`,
`(?U)`, `$` before a line break and patterns that match the empty string. `builtins/slow-arguments.txt` has patterns that
take exponential time in a backtracking engine, for example `^(.*a){12}$`. The generator uses them only with `-Pslow`,
because each such case takes the full time-out of rego4k, and the gate must stay fast.

The pools do not have a byte order mark (U+FEFF): OPA rejects it in the text of a policy, so it gave a parse error for
too many programs.

The seed of program N is (`seed`, N). Thus `-Pseed=S -Pcase=N` makes the same program again.

`Transformations.kt` makes related programs from each program (metamorphic testing):
- `reversed`: the query expressions in the opposite order. The `some` expressions stay first, and `=` replaces `:=`,
  because OPA rejects a var that the query uses before its declaration.
- `swapped`: `a = b` becomes `b = a`.
- `withs-reversed`: the `with` modifiers of each expression in the opposite order.
- `strict`: no change, but a builtin error stops the query. The engines must give the same error and message.
- `in-rule`: the query moves into the body of a rule. The rule compiler and the query compiler must agree.
- `partial`: no change, but the engines evaluate the query partially (`opa eval --partial`), with a part of the input
  unknown. If the input is an object, the unknown is the member with the first key, for example `input.a`. Else it is
  `input`. The engines must give the same residual queries and support modules.
- `layout`: no change, but each rule and the query have line breaks inside their expressions
  (`generation/layout/Layout.kt`). A line break can come before a binary operator, `:=`, `=`, `|`, `in`, `contains`,
  `else`, `with` and `as`, and after `,`, `(`, `[` and `{`. Sometimes a comment line comes before the new line.
  OPA continues an expression across these line breaks, so the result must not change. OPA does not permit a line
  break in other places, for example between a function name and `(`, or before the `[` of a ref.
  A program of seed 1 gets 25 line breaks on average, and 2.3 of them have a comment line.

OPA evaluates each transformed program too. Thus a transformation can also change the result.

### The suite (`opa/suite`)

`SuiteCases.kt` reads the cases of the OPA conformance suite and makes these mutations:
- `original`: no change. This mutation examines the harness.
- `reversed`: the query expressions in the opposite order.
- `swapped`: `a = b` becomes `b = a` in the query.

The fuzzer skips a case that calls `test.sleep` or `opa.runtime`. Only the test runner of OPA has `test.sleep`, and the
value of `opa.runtime` in `opa eval` has the environment of the process.

### The rule index (`opa/index`)

`generation/indexes/IndexGenerator.kt` makes programs for OPA's rule index. The gate seldom reaches the conditions of
the index, so this target examines them apart. A program has one to four definitions of one rule: a complete rule, a
partial set or a function. Each body has one to three conditions in the forms that OPA's index reads, for example
`input.a in ["a", 1]`, `some x in {"a", "b"}; input.b == x`, `data.d.g[input.c]`, `startswith(input.a, "/a")` and
`glob.match("a.*", [], input.b)`. The values of the input and of the base data come from a small pool, so the
conditions often hold.

Each body starts with `to_number("<id>")`. The program is strict, so the first rule that an engine evaluates stops the
query with a builtin error that has the id of the rule. Thus the outcome tells which rule the index of each engine
keeps first. In 10000 programs of seed 7, rego4k and OPA give the same outcome for each program.

The operands of `and` and `or` read only the input and the base data. With an arg of a function that an operand
compares with a constant, the type checker of rego4k does not agree with OPA's (for example
`f(x, y) := 1 if { y == true or input.b == "a"; endswith(y, "/b") }`: rego4k gives a `rego_type_error`).

### The formatter (`formatter/opa-fmt`)

`FormatPrograms.kt` formats each module of a generated program with the formatter of rego4k (`rego4k-formatter`) and with
`opa fmt`. It uses the plain program and the program with line breaks (the transformation `layout`). It examines three properties:
- The text of rego4k is the text of `opa fmt`, byte for byte.
- A second format of rego4k gives the text of a second format of `opa fmt`. `opa fmt` is not always idempotent, for
  example it moves a comment after `:=` to the end of the line.
- Where the two texts differ, they parse to the same rules (`LAYOUT`) or to other rules (`MEANING`). This is the
  equivalence that the AST comparison gives: rego4k must not change the meaning of a module that `opa fmt` keeps.

The target does not compare the formatted text with the source, because `opa fmt` itself does not keep the source AST:
it folds a constant placeholder of a template string into the text (`$"a{0}"` becomes `$"a0"`), and it keeps a
duplicate key of a constant object. It skips a case where the parser of rego4k normalizes a module that `opa fmt` keeps,
for example a duplicate object key: the AST of rego4k cannot hold the module, so `opa fmt` of the text of rego4k is not
`opa fmt` of the source. This is a difference of the parsers, not of the formatters.

The target does not run in the gate (`gateCount` is 0). The fuzzer found a crash of the formatter on a value in
parentheses at the end of the source, without a line break after it (`r := (1 < 3)`); the fix of `Source.loc` removed
it. On 2000 cases of seed 1, the remaining differences are one gap: `opa fmt` writes a keyword in a rule head key as a
ref in brackets (`r[data.d["in"]]`), but rego4k keeps the dot. The nightly run and the soak run surface it.

### The X.509 parser (`x509/damaged`)

`DamagedCertificates.kt` feeds damaged and edge-case certificates to the X.509 parser of rego4k (the port of Go's
crypto/x509 in `rego4k-builtins-stdlib-pure`) through the `crypto.x509.*` and `crypto.parse_private_keys` builtins. It
mutates valid certificates: it flips bytes, truncates, inserts bytes, zeroes a region, or makes random bytes. It
examines two properties:
- The parser does not crash: it gives a value or a clean builtin error, never an exception, an endless loop or a use of
  all the memory. The parser runs through a builtin, so an exception in it becomes an `eval_internal_error`, and the
  target re-throws it, so the fuzzer records it as a crash. A case that takes more than the time limit is a fault too.
- For the certificate parsers (`parse_certificates` and `parse_certificate_request`), rego4k and `opa eval` accept the
  same inputs (`DISPOSITION`). The target does not compare the fields of a parsed certificate, because the JSON of
  rego4k differs from Go's in some rare fields (see `HANDOFF.md`, "x509 output"). It does not compare the disposition of
  the key builtins (`parse_rsa_private_key` and `crypto.parse_private_keys`), because rego4k skips an invalid key block
  where OPA gives Go's error (a documented difference); it only checks that they do not crash.

The seeds are in `certificates.txt`: a sample of the unique certificates of
[x509-limbo](https://github.com/C2SP/x509-limbo) (`limbo.json`, Apache-2.0), with a certificate request and an RSA key.
On 2000 certificates of seed 1, rego4k did not crash, and its certificate parsers agreed with OPA on each one.
Google Wycheproof (https://github.com/C2SP/wycheproof) has no X.509 certificate vectors: it tests crypto primitives, so
x509-limbo gives the certificates.

## Comparison

`comparison/Difference.kt` compares the outcomes:
- Each engine writes each solution as JSON: OPA in its response, and rego4k with `JsonWriter`. `comparison/Json.kt`
  reads this text and writes it again in a canonical form. The canonical form keeps the text of each number, so `1.0`
  and `1` are not the same. It does not use the JSON code of rego4k, because that code is under test.
- The solutions are a multiset: the order has no effect, but duplicates count.
- If both engines give an error with the same code, they agree. For a builtin error (`eval_builtin_error` or
  `eval_type_error`), the messages must also be the same. The messages of other errors have names of files and lines
  that the engines give differently.
- jwx names the fields of a Go struct type in a random order in some messages of OPA, for example
  `struct { D jsontext.Value ...; Kty string ... }`. The comparison sorts these fields before it compares the messages.
- The fuzzer gives each difference one of these kinds:
  - `REGO4K_ERROR`: only rego4k gives an error.
  - `VALUES`: the values of the solutions are not the same.
  - `DUPLICATES`: the solutions have the same values, but a solution occurs a different number of times.
  - `OPA_ERROR`: only OPA gives an error.
  - `ERROR_CODES`: both engines give an error, but the codes are not the same.
  - `MESSAGES`: both engines give a builtin error with the same code, but the messages are not the same.
  - `JSON_TEXT`: the values are the same, but the text of a number is not, for example `1.0` and `1`.
- For the transformation `partial`, the solutions are the residual queries and the support modules
  (`comparison/Residuals.kt`). The two evaluators give other names to the vars that they make, and another order to
  the rules of a support module. Thus the comparison gives these vars new names in the order of their first use, and
  sorts the rules. Each residual query and each support module is one row of the multiset.
- If rego4k throws an exception that is not a `RegoException`, or has no more memory or stack, the code is `rego4k_crash`.
- If rego4k takes more than 5 s, the code is `rego4k_timeout`.
- The transformation `strict` runs a program with strict builtin errors: a builtin error stops the query, as with
  `strict_error` in the suite. In the other cases, a builtin error makes the call undefined.
- If OPA cannot run a case (for example, a conflict of data and rules, or a time-out), the fuzzer counts the case as
  unsupported. For a conflict of data and rules, the server rejects the data, and `opa eval` gives the compile error
  "conflicting rule for data path". The fuzzer prints the number of unsupported cases for each reason.
- An `eval_internal_error` of OPA is a fault of OPA, not of the policy (`engines/OpaFailure.kt`). For example, a lazy
  `with` value gets to a builtin, or the query compiler keeps `print` in the domain of `every`. rego4k does not copy
  these faults, so the fuzzer counts such a case as unsupported.
- If a call of `print` in the domain of `every` in a query has more than one argument, the same fault gives the
  `rego_type_error` "print: arity mismatch". The fuzzer counts such a case as unsupported too.

## Engines

- `Rego4kEngine.kt`: rego4k with `Builtins.stdlib(Re2Engine)`.
- `Opa.kt`: native OPA, the oracle. It uses one of these engines for each case:
  - `OpaServer.kt`: one `opa run --server` process for each worker thread. For each case, the engine replaces the data,
    adds the modules, evaluates the query with `POST /v1/query`, and deletes the modules. It is fast.
    OPA rejects the deletion of a module that another module needs. Thus the engine deletes the modules again until
    all are gone, or it starts a new server. Else a module of one case can change the outcome of the next case.
    A fault of OPA can change the shared empty object of the OPA process (`ast.InternedEmptyObject`). Then
    `rego.metadata.rule()` and `object.union_n([])` give an object with keys in each later case, and a case can get a
    `rego_type_error` "match error" that it does not get alone. Thus after each case, the engine examines the shared
    empty object, array and set with a query. If one of them is not empty, the engine starts a new server.
  - `OpaEval.kt`: one `opa eval` process for each case (about 5 ms). `Opa.kt` uses it if the server cannot give the
    correct outcome: the case calls `print` (the server removes the calls), its input is `null` (the server reads it as
    no input), the case is strict (the server has no strict builtin errors), or its modules need each other (the server
    adds them one at a time). It also uses it if the server rejects the query with a parse error: the server parses a
    query also as rules, but `opa eval` and the `rego` package do not. rego4k copies them, because they define the
    language of a query. For example, the server rejects `not contains(x, "a")`.

## Limits

- The generator does not make `# METADATA`.
- The fuzzer compares only the messages of builtin errors.
- rego4k does not print. Thus the fuzzer compares only the outcome of a case with `print`, not the text that it prints.
- rego4k has the static checks of OPA (`compiler/checks/` and `compiler/typecheck/`), but some edge cases of the safety check and of
  the type checker are not the same. These make `ERROR_CODES` and `OPA_ERROR` groups.
  These checks make `OPA_ERROR` groups.
