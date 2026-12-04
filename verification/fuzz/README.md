# Fuzz: differential testing of rego4k against OPA

The fuzzer makes many cases and evaluates each case in rego4k and in native OPA. OPA is the oracle.
If the two engines do not agree, the fuzzer records a difference.

```sh
./gradlew fuzz -Pseed=1 -Pcount=10000           # 10000 generated programs and their transformations
./gradlew fuzz -Pseed=1 -Pcase=42               # only program 42 of seed 1, to examine a difference again
./gradlew fuzz -Pseed=1 -Pcount=1000 -Pslow     # also the regex patterns that take exponential time in a backtracking engine
./gradlew fuzz -Pmode=suite                     # the mutated cases of the OPA conformance suite
./gradlew fuzz -Pmode=index -Pcount=10000       # 10000 generated programs for the rule index
```

The fuzzer needs the `opa` binary of the same version as the conformance suite (`opaVersion` in `gradle.properties`).
It uses `OPA_BIN` if it is set. If not, it uses `.bench-tools/opa`. To download the binary, run `./gradlew fetchOpa`.
`./gradlew check` does not run the fuzzer.

## Why differential testing

The conformance suite gives a fixed list of cases. Each case examines one feature with a small policy.
Some bugs occur only when two features meet, for example:
- a composite with a ref that binds a var (`y := [a[x], x]`),
- two `with` modifiers on overlapping paths (`with data.a.b as 1 with data.a as {}`),
- a call of a user function with an output argument in a query (`data.example.g(2, 3, z)`).

The number of such combinations is too large for a list of cases. But OPA can give the correct result for each one.
Thus the fuzzer makes random combinations and compares rego4k with OPA.

## The fuzz gate

`./gradlew fuzzGate` runs 4500 generated programs (seed 1, about 30100 cases), and compares the differences with
`known-differences.txt`. It takes about 30 s. The pre-commit hook (`.githooks/pre-commit`) runs it in the devcontainer,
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

On 2026-12-04, the transformation `partial` added 4500 cases to the gate. 401 of them (8.9%) are different from
`opa eval --partial`, and the list holds them. Most of them have `with` modifiers, template strings, `print` or
nondeterministic builtins in the query. They are not analysed yet. A fix of one of them removes its line from the list.

The gate is deterministic: the same code gives the same list. A run of rego4k that takes more than 5 s can make the
gate fail on a slow machine. The pools of the gate do not have the regex patterns of `-Pslow` for this reason.

The fuzzer flag `--gate=FILE` runs the gate: `Gate.kt` holds its seed and its number of programs. The mutation testing
runs the same gate as a JUnit test (`FuzzGateTest` in `verification/mutation`). See [Mutation testing](https://rego4k.dev/verification/#mutation-testing).

## The nightly run

`./gradlew fuzzNightly` runs 50000 generated programs with a new seed each day: the date, for example 20261130.
Thus it finds differences that the fixed seed of the gate does not find. Run it from a schedule, for example each night,
and examine the report in `build/fuzz-nightly/`. It does not fail for a difference. To run the programs of an earlier
night again, give its seed: `./gradlew fuzzNightly -Pseed=20261130`. To examine one program of the night, use
`./gradlew fuzz -Pseed=20261130 -Pcase=N`.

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

## Modes

### `generate` (default)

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

### `suite`

`SuiteCases.kt` reads the cases of the OPA conformance suite and makes these mutations:
- `original`: no change. This mutation examines the harness.
- `reversed`: the query expressions in the opposite order.
- `swapped`: `a = b` becomes `b = a` in the query.

The fuzzer skips a case that calls `test.sleep` or `opa.runtime`. Only the test runner of OPA has `test.sleep`, and the
value of `opa.runtime` in `opa eval` has the environment of the process.

### `index`

`generation/indexes/IndexGenerator.kt` makes programs for OPA's rule index. The gate seldom reaches the conditions of
the index, so this mode examines them apart. A program has one to four definitions of one rule: a complete rule, a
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

## Output

The fuzzer groups the differences by their signature: the kind, the error codes and the rego4k message without names.
A group probably has one cause. But two causes can have the same signature, and one cause can make more than one signature.

For each group, the fuzzer writes `build/fuzz/<N>-<kind>.yaml`. The file has the format of the conformance suite.
The expectation is the outcome of OPA, and a comment gives the outcome of rego4k. Thus you can copy a case into a test.
The first cases of a file are shrunk: `Shrinker.kt` removes rules, expressions, `with` modifiers, `else` branches and
the input while the signature stays the same. The summary on stdout shows the first case of each group.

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
