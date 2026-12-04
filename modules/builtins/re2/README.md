# rego4k-builtins-re2

`rego4k-builtins-re2` holds `Re2Engine`, the RE2 regex engine. With it, the builtins that compile a regex have the
regex syntax, the regex semantics and the linear running time of OPA.

## Contents

`Re2Engine` is a `RegexEngine` of `rego4k-builtins-stdlib-pure`. Give it to the pure builtins:

```kotlin
import rego4k.re2.Re2Engine
import rego4k.stdlib.stdlib

val rego = Rego(Builtins.stdlib.pure(Re2Engine))
```

These builtins use the engine:
- `regex.match`, `regex.is_valid`, `regex.find_n`, `regex.find_all_string_submatch_n`, `regex.split`,
  `regex.replace` and `regex.template_match`.
- `json.verify_schema` and `json.match_schema`, for the `pattern` and `patternProperties` keywords.

## The problem

OPA compiles a regex with Go's `regexp` package. It is an implementation of RE2. `JavaRegexEngine` compiles a regex
with `java.util.regex`. The two engines are different:
- **Running time.** `java.util.regex` backtracks. For example, `regex.match("^(.*a){12}$", "aaa…ab")` with 52 `a`s
  does not finish in 60 s. OPA takes 10 ms. RE2 matches in linear time. If a policy takes a pattern from its input,
  `java.util.regex` lets the input stop the evaluation.
- **Syntax.** `java.util.regex` accepts patterns that Go rejects, for example `(?=a)`, `(a)\1`, `a++`, `\Z` and `(?x)`.
  It rejects patterns that Go accepts, for example `[[:alpha:]]`, `\p{Greek}`, `a{,3}` and `\0`.
- **Semantics.** For example, `$` also matches before a final `\n`, `\s` does not match `\v`, `[a&&b]` is an
  intersection, and `(?U)` has a different meaning.
- **Error messages.** `regex.is_valid` gives the same result only if both engines accept the same patterns.

The engine is [re2j](https://github.com/google/re2j), a Java port of Go's `regexp` package. The builtins in
`rego4k-builtins-stdlib-pure` supply the parts of Go's `regexp` package that do not depend on the engine: the empty matches
of `FindAll`, `Split` and `ReplaceAll`, the expansion of `$1` and `${name}`, and OPA's templates.

re2j does not have the limits of Go's parser. Without them, a short pattern can use all the memory, for example
`((a{1000}){1000}){1000}`, or overflow the stack, for example 50000 nested groups. `GoParserLimits` applies Go's limits
before re2j compiles a pattern.

## Why it is a separate module

- **A dependency.** re2j is a third-party library. If an application does not need it, it does not get it.
- **A choice of semantics.** The two engines accept different patterns and give different matches. Each application
  chooses its engine explicitly. With this module, a policy gives the same decision as in OPA.

## The differences from OPA that remain

- A name of two groups: Go accepts `(?P<n>a)(?P<n>b)`, but re2j rejects it.
- Unicode: re2j 1.8 has older Unicode tables than Go. For example, it does not know the scripts `\p{Kawi}` and
  `\p{Nag_Mundari}`, or the letters that Unicode 15 added.
- Go's limit on the number of characters in the classes of a pattern: Go rejects, for example, 30000 `\pL`s as
  "expression too large". `GoParserLimits` does not apply this limit.
- `GoParserLimits` does not factor out the common prefixes of alternatives, as Go does. Thus it can reject a very
  large alternation that Go accepts. If a pattern is over a limit and also has a syntax error, the error message can
  be different from Go's.

## Dependencies

- [`rego4k-builtins-stdlib-pure`](../stdlib-pure/README.md) (`api`): the API of a regex engine, and `Builtins.stdlib.pure(regex)`.
- re2j (`com.google.re2j:re2j`).
