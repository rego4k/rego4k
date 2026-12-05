# Divergences from OPA

In these cases, rego4k gives a different result from [OPA](https://www.openpolicyagent.org), on purpose.

## Regex with `java.util.regex`

OPA uses Go's [RE2](https://github.com/google/re2) engine, the regex library of Google. `JavaRegexEngine` uses
`java.util.regex`, because it has no dependencies. Its **syntax**, its **semantics** and its **running time** are
different from RE2:

```rego divergences-regex
```

`Builtins.Pure.stdlib(regex)` needs a **regex engine**, so each application chooses one.

For OPA's behaviour, use `Re2Engine` of [`rego4k-builtins-re2`](/docs/modules/#rego4k-builtins-re2):
`Rego(Builtins.Pure.stdlib(Re2Engine))`. See its
[README](modules/builtins/re2/README.md).

## A rule and base data at the same path

OPA **rejects** this at compile time. rego4k gets the data only when it evaluates a query, so it does not reject it.
The **base data** wins:

```rego divergences-base-data
```

If you want OPA's behaviour, do not give base data and rules at the same path.

## The depth of nesting of JSON and YAML

OPA gives an error for JSON or YAML with more than **10000 levels** of nesting (`exceeded max depth`). rego4k has **no
limit** on the depth.

rego4k reads, compares and writes values **without recursion**, so a deep value does not overflow the stack.

## ML-DSA signatures in a certificate chain

`crypto.x509.parse_and_verify_certificates` and `crypto.x509.parse_and_verify_certificates_with_options` use a port
of Go's `Certificate.Verify`. The **JDK** does the RSA and Ed25519 signature math.

Java 21 has no **ML-DSA**, so rego4k does not accept a certificate that an ML-DSA key signed. OPA accepts it.

## The order of a set term or an object term

When OPA first reads a set that a **set term** with non-constant items makes, it iterates the items in the order of the
**compiled terms**. An **object term** with a non-constant key is the same: OPA iterates its keys in the order of the
compiled key terms.

A **cached read** of the same rule, and every other set or object, iterates in the **order of values**. rego4k always
iterates a set or an object in the order of values.

The two engines give the same **set of solutions**, but the **order of the solutions** can differ. Thus the
**order of errors** can differ, for example which of two operand errors comes first in strict mode:

```rego divergences-term-order
```

The order of the solutions also shows in the **value of an array comprehension**:

```rego divergences-term-order-values
```

To copy OPA, a set or an object value would need a second order that each cache and builtin removes.

## `opa test`

`rego4k test` and `TestRunner` give the **outcomes** and the **text** of `opa test`, with these differences:

- the **order** of the tests,
- no **traceback** after an error,
- no **time limit**.

The [README of `rego4k-testing-core`](modules/testing/core/README.md#differences-from-opa-test)
lists them, with the flags that are not supported, for example `--coverage` and `--bench`.

## The conflict errors

OPA 1.23.0 lists the conflicting values of a conflict, with the location of each rule:

```text
eval_conflict_error: rule data.p.x produced conflicting values:
  1 at policy.rego:3
  2 at policy.rego:4
```

rego4k gives the **first line**, without the `:` and the list. The conformance suite compares only the **start of the
message**.

## The trace and the explanations

The **tracer** gives the events of OPA's trace, and `Explanation` gives OPA's text of `opa eval --explain` (see
[`rego4k-core`](/docs/modules/#rego4k-core)).

`OpaExplanationTest` compares the forms `full`, `notes` and `fails` with OPA on its own policies. It also compares the
form `full` on each case of OPA's **conformance suite**. In **2045 of the 2193 cases** without an expected error, the
text is the same.

[`explanations/differences.txt`](https://github.com/rego4k/rego4k/blob/main/modules/builtins/stdlib-impure/src/test/kotlin/rego4k/tracers/explanations/differences.txt) lists the other cases. These are the differences.

### The numbers of the vars of the compiler

OPA's compiler gives each **var** that it makes the name `__localN__`, or `__localqN__` in a query. rego4k's compiler
gives **other numbers**, and the vars of the traced evaluation have numbers from 1000000.

The **comparison** renames the vars in the order of their first use.

```rego divergences-local-vars
```

### Template strings

OPA's compiler makes a **template string** a call of `internal.template_string`, with a set comprehension for each
placeholder. rego4k evaluates the template string as **one term**, so its trace has **fewer steps**.

```rego divergences-template-strings
```

### A collection with calls in the head of a rule

OPA keeps the **collection** in the head, and evaluates only the calls in the body. rego4k evaluates the collection in
an **expression of its own**, so its trace has one more `Eval` and `Redo`.

```rego divergences-head-collection
```

### `not` with calls, and `rego.metadata`

For `not` with calls in its expression, OPA's compiler makes a **body** of `not` with the calls in it. rego4k keeps
the **expression**.

OPA gives the value of `rego.metadata.chain()` and `rego.metadata.rule()` in an **expression of its own**. rego4k puts
the value in the **expression of the call**.

```rego divergences-not-calls
```

### `with` that replaces a builtin or a function with a rule

rego4k evaluates the rule when it **applies the `with`**. OPA evaluates the rule when the expression **calls the
builtin**. Thus the steps of the rule come at another place.

```rego divergences-with-function
```

### Rules at constant keys of a ref head

For a ref with a key into rules at constant keys, OPA looks up the rules of **each key**, and its `Index` has the key.
rego4k looks up **all the rules** of the ref one time.

```rego divergences-ref-head
```

### Unifications in the `debug` explanation

OPA gives a `Unify` event at **each step** of its unification, also for the keys and the values of a ref with vars.
rego4k gives a `Unify` event for **each unification of an expression** (`=` and `:=`), and for the args of a function.

Thus the `debug` explanation of rego4k has **fewer lines**. The other forms have no `Unify` events.

```rego divergences-unify
```

### An error stops the trace

With `strict-builtin-errors`, OPA **keeps an error** of a builtin and continues the evaluation as if the call were
undefined. At the end, it gives the first error. rego4k **stops at the error**, so its trace ends there.

After any error, `opa eval` evaluates the query a **second time**, and its explanation has the steps of both
evaluations. The **REST API** gives no explanation with an error, as OPA's.

```rego divergences-error-trace
```

### The JSON form of an explanation

Without `pretty`, the REST API gives the events as **JSON objects** with the AST of each node. These are the
differences:

- The node of a **rule** has the ref of the rule from `data`. OPA gives the ref in the package.
- The `index` of each **expression** is 0. OPA gives the index in the body.
- The names of the **vars** in a node are the names of the trace, not the names of OPA's compiler.

```rego divergences-json-explanation
```

## Partial evaluation

`OpaPartialEvaluationTest` compares the **partial evaluation** with OPA's. In **2174 of the 2193 cases** of OPA's suite
(with `input` unknown, and without an expected error), and in each of its own 27 policies, the JSON is the same. The
comparison renames the vars that the evaluators make. With `--shallow-inlining`, **2158 of the 2193 cases** give the
same JSON.

`partial/differences.txt` lists the other **19 cases** without options:

- **A `not` without braces** in a module that enables `not { }`: OPA's AST has a `not` node, and rego4k has a negated
  expression. The residual queries have the other form (12 cases).
- **A template string** in a closure that the evaluator saves: the body has one more expression of rego4k's compiler
  (1 case).
- **A `with` value** that replaces a function and needs an evaluation, for example `with f as [1 | true][0]` (4 cases).
- **A type error**: for one case, OPA gives a type error, and rego4k gives a residual query with
  `time.now_ns(time.now_ns())`. The reason is not known yet (1 case).
- **`or` in a rule head**: one case gives one more residual expression. The reason is not known yet.

As OPA, the partial evaluator **type-checks** each residual query and each body of a support rule, and drops a body
with a type error. It has OPA's options `--disable-inlining`, `--shallow-inlining` and `--nondeterminstic-builtins`.
With `--shallow-inlining`, the list has **35 cases**:

- **A `not`**: OPA saves a `not` node, and rego4k saves a negated expression (23 cases).
- **A template string**: rego4k's compiler keeps one more var. Without copy propagation, the residual query binds it
  (7 cases).
- **A `with` value** that replaces a function, as without the option (4 cases), and the type error of `time.now_ns`
  (1 case).

The **fuzz gate** compares the partial evaluation too (the transformation `partial`). **16 of its 4500 cases** are
different from OPA, and `known-differences.txt` lists them. rego4k does not copy these **faults of OPA** (6 cases):

- A `with` changes the source of another `with` (see [below](#a-with-changes-the-source-of-another-with)), and the
  residual query shows the changed value (3 cases).
- A saved `every` in a closure refers to vars that the residual query does not bind, for example
  `every __local0__, __local1__ in __local8__` (2 cases).
- For `y = {"b"}; y[z] = z with input.b as input.a[0]` with `input.a` unknown, OPA gives no residual query. But the
  query has a solution if `input.a[0]` is defined (1 case).

In the other 10 cases, the **form** of the residual query is different:

- **The rule index**: OPA's partial evaluation leaves out a rule that the known data excludes. rego4k does not use the
  index there. Thus a rule with an `else` branch can stay as a ref, for example `data.p.r` instead of `input.a` (2 cases).
- **The names of the vars**: the bindings are in the order of the names that the evaluators make (2 cases).
- **`rego.metadata.*`** in a closure: OPA binds the metadata to one more var (2 cases).
- **A closure in a `with` value** in a closure of the query: OPA leaves its refs in their calls, and rego4k moves them
  into vars (2 cases).
- **A template string and a call** in one `not`: rego4k evaluates the call first (1 case).
- **A ref that another expression repeats**: OPA has one more expression `data.p.r` before `x = data.p.r[y]`. The reason
  is not known yet (1 case).

`rego4k eval --partial` writes only `--format json`. It cannot write the residual queries as Rego text, so
`--format pretty` and `--format source` are errors. The partial evaluator has **no trace**: `--explain` with
`--partial` is an error, and the parameter `explain` of the Compile API (`POST /v1/compile`) gives no explanation.
The evaluators also give other numbers to the vars that they make, for example `__local2__1` and `__local0__1`.

The Compile API of rego4k's server has OPA's requests, responses and errors. OPA 1.23.0 stops the request with a panic
for an unknown that is not a ref, for example `1`. rego4k gives 400 with `error(s) occurred while parsing unknowns`.
For a query that is only a comment, OPA gives `missing required 'query' value`, and rego4k gives a parse error.
rego4k does not have the route `/v1/compile/{path}`, which translates the residual queries to SQL or UCAST filters.

The partial evaluator runs on a thread with a **large stack**, because it is a recursion of the JVM.

## Faults in OPA

rego4k does not copy these faults of OPA 1.23.0:

### A `with` changes the source of another `with`

A `with` on a part of a document that another `with` replaces changes the **source of the replacement**, and the
change **stays** after the `with`. In rego4k, a `with` changes **only its target**.

```rego divergences-with-source
```

### A ref in a `with` value stays a ref

In some places, OPA **does not evaluate** a ref in a `with` value, and the value holds the ref. rego4k **evaluates**
the ref.

```rego divergences-with-ref
```

If a **builtin** gets such a value, its result or its error is not correct. For example:

- `io.jwt.encode_sign` gives "illegal value: data.p.base" in a comprehension in a `with` value.
- A **rule error** in `data.p.r` does not stop the query.

If OPA gives `eval_internal_error`, the **fuzzer** counts the case as unsupported. In other cases, the fuzzer finds a
**difference**, for example the fuzz cases `g13-888` and `g15-5701`.

### A set term with equal items

A set term with two items that become equal gives **each item** when OPA iterates over it, but `count` gives **1**. In
rego4k, a set has **no duplicates**.

```rego divergences-set-duplicates
```

### A var that an object key of its own pattern binds

If OPA reads a var that an object key of its own pattern binds, OPA **crashes**.

- **In a rule body**, the expression has a solution in both engines, and the var gets no value. If a later expression
  reads the var, OPA crashes, and rego4k gives an error: `var v is unbound`.
- **In a query**, `opa eval` also crashes when it writes the binding of the var. rego4k gives a solution without a
  binding.

```rego divergences-object-key-pattern
```

### An object term with equal keys

An object term with two keys that become equal has **one key and two values** in OPA. In rego4k, the **later key**
wins.

```rego divergences-object-duplicate-keys
```

### `print` and a comprehension in a `with` value

If an expression calls `print` and has a `with` value with a comprehension, a **local var** of the comprehension gets
the argument of `print` in the result of the query. rego4k gives **no binding**.

```rego divergences-print-with
```

### `print` in the domain of `every` in a query

OPA's **query compiler** does not rewrite a `print` call in the domain of `every`. Its `rewritePrintCalls` does not
walk into the domain of an `every`, and only the **rule compiler** walks each nested body again (`WalkBodies`).

The same body in a rule has no error. rego4k gives the **result of the rule**. If the rule has an error, for example
`var v is undeclared`, the query has the same error in rego4k.

```rego divergences-print-every
```

### `every` in a comprehension in `every` in a query

OPA's **query compiler** does not rewrite the vars of an `every` in a comprehension in the domain of another `every`.
Then the result of the query has **bindings** of these vars, with the values of other terms of the query. rego4k gives
**no binding**.

```rego divergences-every-every
```

The same occurs for an `every` in a comprehension in the **body** of another `every`:

```rego divergences-every-every-body
```

### The index of a comprehension

OPA keeps the values of a comprehension in an **index**, by the values of the outer vars that its body reads. To make
the index, OPA evaluates the body with these vars **unbound**. Thus the body can call a builtin or read a rule for a
value that the outer var does not have.

If that call gives an **error** in strict mode, or the rule has a **conflict**, OPA gives the error. rego4k evaluates
the body only with the value of the outer var:

```rego divergences-comprehension-index
```

### The time of a UUID of version 1 or 2

The field `time` of `uuid.parse` is the time of the UUID in nanoseconds since 1970. OPA computes it in an **int64**.
For a time before the year 1678, the value **overflows**. rego4k gives the exact number, which is negative:

```rego divergences-uuid-time
```

### Outputs of a call that `every` gets

OPA's **safety check** keeps the outputs of a call that it cannot order yet in a **buffer**, and gives them to an
`every` that it examines next (`outputVarsForExpr`). Thus a var can become **safe** without an expression that binds
it.

rego4k gives "var _ is unsafe", as OPA does without the `every`.

```rego divergences-every-outputs
```

### `every` before the last call of a body

The same **buffer** of `outputVarsForExpr` can also make OPA **reject a safe body**. If a call with an output argument
is the last expression, and an `every` before it reads that var, the buffer still holds the var.

OPA reads it as an output of the `every` ("closure-self"), so it never adds the `every`. rego4k **accepts the body**,
as OPA does if another expression follows the call.

```rego divergences-every-before-call
```

If another expression reads the var between the `every` and the last call, OPA adds the `every` **after that
expression**. rego4k adds the `every` **after the call**, as OPA does if a further expression follows the call.

Thus an **error** in the `every` can stop the query in rego4k, and the other expression can **fail first** in OPA:

```rego divergences-every-after-read
```

### The name of an undeclared var of a template string in a query

If a var of a template string in a query is undeclared, OPA gives the **name that its compiler gave** to the var, for
example `__localq2__`. OPA uses the names of the compiler of the modules there, so it cannot find the name of the source.

rego4k gives the **name of the source**. In a rule, the two engines give the same name.

```rego divergences-template-query-name
```

### An unsafe var with a closure

OPA's **safety check** does not find an **unsafe var** of an expression with a closure that reads a var of the body.
rego4k gives "var unbound is unsafe".

```rego divergences-unsafe-closure
```

### A conflict of `walk` in a body that stops early

OPA can stop the evaluation of a body at its **first solution**, for example the body of a rule with a constant value,
or of `every`. Then OPA also stops a call of `walk`, which gives more than one result. If such a call gives the value
of a rule, OPA does not see the **conflict** of the rule. rego4k gives `eval_conflict_error`.

```rego divergences-walk-early-exit
```

### The type of an object term depends on other rules

OPA's type checker gives an object term the type of its **last key** that is not a constant. It sorts the keys by the
names `__localN__` of the vars of the compiler, as **text**: `__local10__` comes before `__local9__`. Thus a local var
in **another rule** can add or remove a type error.

rego4k compares the **numbers**, so the result does not depend on other rules.

```rego divergences-local-var-order
```

## Faults in OPA that rego4k copies

rego4k copies a fault of OPA when the fault is **deterministic** and **simple to copy**, so that a policy gives the
same result in both engines.

### `not` and `with` on a call of `rego.metadata.*`

Before it evaluates a body, OPA **replaces each call** of `rego.metadata.rule()` and `rego.metadata.chain()` with its
value. It then **drops** the `not` and the `with` modifiers of that expression. rego4k gives the same results.

```rego divergences-metadata-not-with
```

A policy has no reason to write `not rego.metadata.rule()`. With no `# METADATA` block, the value is **`{}`**, not
undefined. In both engines, `not rego.metadata.rule()` is **true** even for a rule that has a block.

To find a rule with **no block**, write this:

```rego divergences-metadata-empty
```

### `object.subset` with an array and a set

If the first argument of `object.subset` is an array and the second is a set, OPA **counts** the items of the array
that the set has. It stops when the count is the size of the set. Thus a repeated item counts again, and an **empty
array** gives `false`, even for the empty set. rego4k gives the same results.

```rego divergences-object-subset
```
