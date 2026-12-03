# Divergences from OPA

In these cases, rego4k gives a different result from OPA, on purpose.

## Precision of numbers

OPA computes `round`, `floor`, `ceil` and `abs` of a number outside the int32 range, and some divisions of large
numbers, with a Go `big.Float` (`arithmetic.go`). `SetString` gives this `big.Float` a mantissa of 64 bits, so OPA loses
precision. rego4k computes these numbers exactly:

```rego
round(12345678901234567890123)  # OPA: 12345678901234567889920          rego4k: 12345678901234567890123
floor(1e30 + 0.5)               # OPA: 1000000000000000000024696061952  rego4k: 10 to the power 30
ceil(1e28)                      # OPA: 9999999999999999999731564544     rego4k: 10 to the power 28
ceil(1e400)                     # OPA: 10000000000000000000281880683947... (401 digits)
                                # rego4k: exactly 10 to the power 400
```

The two results differ only for a number that a mantissa of 64 bits cannot hold. Such a number has more than 19
significant digits, or an exponent of 28 or more.

## Regex with `java.util.regex`

OPA uses Go's RE2 engine. `Builtins.stdlib` uses `java.util.regex`, because it has no dependencies. Its syntax, its
semantics and its running time are different from RE2:

```rego
regex.is_valid("(?=a)")          # OPA: false  java.util.regex: true (a look-ahead)
regex.match("[[:alpha:]]", "b")  # OPA: true   java.util.regex: false (it reads the characters : a l p h)
regex.match("a$", "a\n")         # OPA: false  java.util.regex: true ($ also matches before a final \n)
regex.match("^(.*a){12}$", x)    # x of 53 characters: OPA takes 10 ms, java.util.regex does not end in 60 s
```

For OPA's behaviour, use [`rego4k-builtins-re2`](modules/builtins/re2/README.md): `Rego(Builtins.stdlib + Builtins.re2)`. See its
[README](modules/builtins/re2/README.md).

## A rule and base data at the same path

OPA rejects this at compile time. rego4k gets the data only when it evaluates a query, so it does not reject it. The
base data wins:

```rego
package p

x := 1   # with the data {"p": {"x": 5}}: OPA gives a compile error, rego4k gives data.p.x == 5
```

If you want OPA's behaviour, do not give base data and rules at the same path.

## The depth of nesting of JSON and YAML

OPA gives an error for JSON or YAML with more than 10000 levels of nesting (`exceeded max depth`). rego4k has no limit
on the depth. It reads, compares and writes values without recursion, so a deep value does not overflow the stack.

## ML-DSA signatures in a certificate chain

`crypto.x509.parse_and_verify_certificates` and `crypto.x509.parse_and_verify_certificates_with_options` use a port
of Go's `Certificate.Verify`. The JDK does the RSA and Ed25519 signature math. Java 21 has no ML-DSA, so rego4k does not
accept a certificate that an ML-DSA key signed. OPA accepts it.

## The order of a set term

When OPA first reads a set that a set term with non-constant items makes, it iterates the items in the order of the
compiled terms. A cached read of the same rule, and every other set, iterates in the order of values. rego4k always
iterates a set in the order of values. The solutions are the same. Only the order of errors can differ, for example
which of two operand errors comes first in strict mode. To copy OPA, a set value would need a second order that each
cache and builtin removes.

## `opa test`

`rego4k test` and `TestRunner` give the outcomes and the text of `opa test`, with some differences: the order of the
tests, no traceback after an error, and no time limit. The [README of `rego4k-testing-core`](modules/testing/core/README.md#differences-from-opa-test)
lists them, with the flags that are not supported, for example `--coverage` and `--bench`.

## The conflict errors

OPA 1.23.0 lists the conflicting values of a conflict, with the location of each rule:

```text
eval_conflict_error: rule data.p.x produced conflicting values:
  1 at policy.rego:3
  2 at policy.rego:4
```

rego4k gives the first line, without the `:` and the list. The conformance suite compares only the start of the message.

## The trace and the explanations

The tracer gives the events of OPA's trace, and `Explanation` gives OPA's text of `opa eval --explain` (see
[`rego4k-core`](modules/core/README.md)). `OpaExplanationTest` compares the forms `full`, `notes` and `fails` with OPA
on its own policies, and the form `full` on each case of OPA's conformance suite. In 2045 of the 2193 cases without an
expected error, the text is the same. [`explanations/differences.txt`](https://github.com/rego4k/rego4k/blob/main/modules/builtins/stdlib-impure/src/test/kotlin/rego4k/tracers/explanations/differences.txt) lists the other cases. These are the differences.

### The numbers of the vars of the compiler

OPA's compiler gives each var that it makes the name `__localN__`, or `__localqN__` in a query. rego4k's compiler
gives other numbers, and the vars of the traced evaluation have numbers from 1000000. The comparison renames the vars
in the order of their first use.

```rego
count(input.xs) > 1   # OPA: __local0__ = input.xs; count(__local0__, __local1__); gt(__local1__, 1)
                      # rego4k: __local1000000__ = input.xs; count(__local1000000__, __local3__); gt(__local3__, 1)
```

### Template strings

OPA's compiler makes a template string a call of `internal.template_string`, with a set comprehension for each
placeholder. rego4k evaluates the template string as one term, so its trace has fewer steps.

```rego
x := $"{input.a} {input.b}"   # OPA: Eval internal.template_string([__localq0__, " ", __localq2__], __localq4__)
                              # rego4k: Eval __localq0__ = $"{{...}} {{...}}"
```

### A collection with calls in the head of a rule

OPA keeps the collection in the head, and evaluates only the calls in the body. rego4k evaluates the collection in an
expression of its own, so its trace has one more `Eval` and `Redo`.

```rego
p := [count(a), count(b)] if { a := "x"; b := "yz" }   # rego4k: Eval __local4__ = [__local2__, __local3__]
```

### `not` with calls, and `rego.metadata`

For `not` with calls in its expression, OPA's compiler makes a body of `not` with the calls in it. rego4k keeps the
expression. OPA gives the value of `rego.metadata.chain()` and `rego.metadata.rule()` in an expression of its own,
and rego4k puts the value in the expression of the call.

```rego
not plus(input.x, input.y) = input.z   # OPA: Eval not {__local0__ = input.x; __local1__ = input.y; ...}
```

### `with` that replaces a builtin or a function with a rule

rego4k evaluates the rule when it applies the `with`. OPA evaluates the rule when the expression calls the builtin.
Thus the steps of the rule come at another place.

```rego
p if q with time.now_ns as f   # rego4k: the steps of f before q. OPA: the steps of f in q.
```

### Rules at constant keys of a ref head

For a ref with a key into rules at constant keys, OPA looks up the rules of each key, and its `Index` has the key.
rego4k looks up all the rules of the ref one time.

```rego
q[1] := 1
q[2] := 1
p := count([x | q[x]])   # OPA: Index data.test.q[1] (matched 1 rule)   rego4k: Index data.test.q (matched 2 rules)
```

### Unifications in the `debug` explanation

OPA gives a `Unify` event at each step of its unification, also for the keys and the values of a ref with vars. rego4k
gives a `Unify` event for each unification of an expression (`=` and `:=`), and for the args of a function. Thus the
`debug` explanation of rego4k has fewer lines. The other forms have no `Unify` events.

```rego
x := input.xs[i]   # OPA: Unify x = input.xs[i], Unify 0 = i, Unify 1 = x, ...   rego4k: Unify x = input.xs[i]
```

### An error stops the trace

With `strict-builtin-errors`, OPA keeps an error of a builtin and continues the evaluation as if the call were
undefined. At the end, it gives the first error. rego4k stops at the error, so its trace ends there. After any error,
`opa eval` evaluates the query a second time, and its explanation has the steps of both evaluations. The REST API
gives no explanation with an error, as OPA's.

```rego
p if 1 / 0 == 1   # strict: OPA: Fail div(1, 0, __local0__), then more steps   rego4k: the trace ends at the call
```

### The JSON form of an explanation

Without `pretty`, the REST API gives the events as JSON objects with the AST of each node. The node of a rule has the
ref of the rule from `data`, and the `index` of each expression is 0. OPA gives the ref in the package and the index in
the body. The names of the vars in a node are the names of the trace, not the names of OPA's compiler.

```rego
allow if input.user == "alice"   # OPA: {"head": {"name": "allow", "ref": [allow], ...}}   rego4k: the ref data.app.allow
```

## Partial evaluation

`OpaPartialEvaluationTest` compares the partial evaluation with OPA's. In 2168 of the 2193 cases of OPA's suite (with
`input` unknown, and without an expected error), and in each of its own 10 policies, the JSON is the same. The
comparison renames the vars that the evaluators make. `partial/differences.txt` lists the other 25 cases:
- A `not` without braces in a module that enables `not { }`: OPA's AST has a `not` node, and rego4k has a negated
  expression. The residual queries have the other form (12 cases).
- A template string in a closure that the evaluator saves: the body has one more expression of rego4k's compiler (7
  cases).
- A `with` value that replaces a function and needs an evaluation, for example `with f as [1 | true][0]` (4 cases).
- OPA type-checks each residual query and drops a query that fails. rego4k does not type-check them (1 case).
- One case of `or` in a rule head gives one more residual expression. The reason is not known yet.

The partial evaluator has no option for `--disable-inlining`, `--shallow-inlining` or
`--nondeterminstic-builtins`. It runs on a thread with a large stack, because it is a recursion of the JVM.

## Faults in OPA

rego4k does not copy these faults of OPA 1.23.0:

### A `with` changes the source of another `with`

A `with` on a part of a document that another `with` replaces changes the source of the replacement, and the change
stays after the `with`. In rego4k, a `with` changes only its target.

```rego
x with data.d as data.p.base with data.d.a as {}   # OPA also changes data.p.base
t := 1 with input as data.d with input.a as 2      # after this query expression, data.d has the key a in OPA
```

### A ref in a `with` value stays a ref

In some places, OPA does not evaluate a ref in a `with` value, and the value holds the ref. rego4k evaluates the ref.

```rego
every v in [1] { v; x := data.d with data.d.a as data.p.r; print(x) }   # OPA prints {"a": data.p.r}
```

If a builtin gets such a value, its result or its error is not correct. For example, `io.jwt.encode_sign` gives
"illegal value: data.p.base" in a comprehension in a `with` value, and a rule error in `data.p.r` does not stop the
query. If OPA gives `eval_internal_error`, the fuzzer counts the case as unsupported. In other cases, the fuzzer finds
a difference, for example the fuzz cases `g13-888` and `g15-5701`.

### A set term with equal items

A set term with two items that become equal gives each item when OPA iterates over it, but `count` gives 1. In rego4k,
a set has no duplicates.

```rego
x = "p"; some y in {x, "p"}   # OPA: 2 solutions   rego4k: 1 solution
```

### A var that an object key of its own pattern binds

If OPA reads a var that an object key of its own pattern binds, OPA crashes. rego4k gives no solution for that
expression, as OPA does, and it does not crash later.

```rego
v = {v: 1}   # no solution in both engines; a later read of v crashes OPA
```

### An object term with equal keys

An object term with two keys that become equal has one key and two values in OPA. In rego4k, the later key wins.

```rego
x = "a"
o := {"a": 1, x: 2}   # both engines: o == {"a": 2} and count(o) == 1
o.a                   # OPA: 1   rego4k: 2
some v in o           # OPA: 1, two times   rego4k: 2, one time
```

### `print` and a comprehension in a `with` value

If an expression calls `print` and has a `with` value with a comprehension, a local var of the comprehension gets the
argument of `print` in the result of the query. rego4k gives no binding.

```rego
print("p") with input.a as [x | y := 1]   # OPA gives the binding y = ["p"]
```

### `print` in the domain of `every` in a query

OPA's query compiler does not rewrite a `print` call in the domain of `every`. Its `rewritePrintCalls` does not walk
into the domain of an `every`, and only the rule compiler walks each nested body again (`WalkBodies`). The same body in
a rule has no error. rego4k gives the result of the rule.

```rego
every m in [1 | print(input.x, 0)] { m }   # OPA: "print: arity mismatch"
every m in [1 | print(1)] { m }            # OPA: eval_internal_error
```

### `every` in the domain of `every` in a query

OPA's query compiler does not rewrite the vars of an `every` in a comprehension in the domain of another `every`. Then
the result of the query has bindings of these vars, with the values of other terms of the query. rego4k gives no
binding.

```rego
every k in [1, 2] { k > 0 }; every e in [true | every i in [3] { i > 0 }] { e }   # OPA gives the binding i = [true]
```

### Outputs of a call that `every` gets

OPA's safety check keeps the outputs of a call that it cannot order yet in a buffer, and gives them to an `every` that
it examines next (`outputVarsForExpr`). Thus a var can become safe without an expression that binds it. rego4k gives
"var _ is unsafe", as OPA does without the `every`.

```rego
y[s] < sprintf(s, ["a"]); every z in ["p"] { y; z }; y = {"a": "a"}   # OPA accepts it, then eval_internal_error
```

### `every` before the last call of a body

The same buffer of `outputVarsForExpr` can also make OPA reject a safe body. If a call with an output argument is the
last expression, and an `every` before it reads that var, the buffer still holds the var. OPA reads it as an output of
the `every` ("closure-self"), so it never adds the `every`. rego4k accepts the body, as OPA does if another expression
follows the call.

```rego
every y in [1] { x == y }; abs(1, x)         # OPA: "var x is unsafe"   rego4k: x == 1
every y in [1] { x == y }; abs(1, x); true   # both engines: x == 1
```

### An unsafe var with a closure

OPA's safety check does not find an unsafe var of an expression with a closure that reads a var of the body. rego4k
gives "var unbound is unsafe".

```rego
q contains x if { x = 1; {"a" | x} > unbound }   # OPA accepts it, then eval_internal_error
```

## Faults in OPA that rego4k copies

rego4k copies a fault of OPA when the fault is deterministic and simple to copy, so that a policy gives the same
result in both engines.

### `not` and `with` on a call of `rego.metadata.*`

Before it evaluates a body, OPA replaces each call of `rego.metadata.rule()` and `rego.metadata.chain()` with its
value. It then drops the `not` and the `with` modifiers of that expression. rego4k gives the same results.

```rego
not rego.metadata.rule()                             # true, although rego.metadata.rule() always has a value
rego.metadata.rule() with rego.metadata.chain as 1   # the with has no effect
```

A policy has no reason to write `not rego.metadata.rule()`. With no `# METADATA` block, the value is `{}`, not
undefined. In both engines, `not rego.metadata.rule()` is true also for a rule that has a block. To find a rule with no
block, write this:

```rego
rego.metadata.rule() == {}
```
