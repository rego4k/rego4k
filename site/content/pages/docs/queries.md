# Queries and results

A compiled policy (`Rego.Policy`) evaluates queries. A query is Rego text, for example `data.authz.allow` or
`x := data.authz.reasons; count(x) > 0`.

Each function **parses** and **compiles** the query, and **evaluates** it with an input and data. The functions give
the result in different **forms**.

## The forms of a result

| Function | The result | Use it for |
|---|---|---|
| `allowed(query, input, data)` | `true` only if the query has one solution with no bindings, and its value is `true` | A decision, as `ResultSet.Allowed()` of OPA's Go API. |
| `eval(query, input, data)` | The value of the single expression, or `null` if it is undefined | Any other value, for example a set of reasons. |
| `query(query, input, data)` | One map of the bindings of the vars for each solution | A query with vars, for example `some x in data.users`. |
| `prepare(query)` | A `Prepared` query, parsed and compiled one time | A query that the application evaluates for each request. |

```kotlin docs-queries-forms
```

Do not count the **solutions** of `query` for a **decision**. As in [OPA](https://www.openpolicyagent.org), a query with one expression and no vars has a
solution when the value is `false`: `1 == 2` gives one solution with no bindings.

## The result of a prepared query

`Prepared.result` gives a `QueryResult`:

- the **solutions**;
- the **value** of each expression;
- the **provided** values that the query read;
- whether it called an **impure** builtin.

It takes the **time**, the **local zone** and the **runtime** of the query too. Thus a query that read the time can be
evaluated again with the same time, and gives the same result.

```kotlin docs-queries-result
```

See [A builtin is pure, provided or impure](/builtins/#a-builtin-is-pure-provided-or-impure) for the provided values,
and [Signed decisions and inputs](/docs/signing/) for a result that an auditor can reproduce.

## Errors

A **parse error**, a **compile error** and an error of an **evaluation** (for example a conflict of two values of a
complete rule) are a `RegoException`.

- Its `code` and its message are the **code and the message of OPA**.
- Its `location` has the **name of the module** and the **line**.

As in OPA, an error of a **builtin** makes the call **undefined**. To stop the query at the error, give
`strictBuiltinErrors = true`.

```kotlin docs-queries-errors
```

## The budget of an evaluation

A policy can loop for a long time, or make a very large value, for example `numbers.range(1, 1000000000)`. If the
policies or the queries come from people that you do not trust, give each evaluation a **budget**.

- `Budget(time, steps)` limits the **time** of one evaluation and its number of **steps**.
- The evaluator spends one step for each body, each item of an iteration and each call. A builtin also spends one step
  for each item or character of its result, before it makes a large result.
- If an evaluation uses more than its budget, it stops with **OPA's error** of a cancelled query: the code
  `eval_cancel_error` and the message `caller cancelled query execution`.

Give the budget to `Rego` for all the queries, or to `Prepared.result` for one query. By default, a `Rego` has
`Budget.UNLIMITED`. `BudgetedRego(rego, budget)` gives another budget to a `Rego` that you did not make.

```kotlin docs-queries-budget
```

A time alone does not limit the **memory**: a builtin can use all the memory before the time is over. Thus give a
server that evaluates the policies of other people both limits.

## The trace of a query

`query` and `Prepared.result` take a `Tracer`, which gets each step of the evaluation as a `TraceEvent`.

- The **events of OPA's trace**, in OPA's order: `Enter`, `Exit`, `Eval`, `Redo`, `Fail`, `Unify`, `Index` and `Note`.
- Other events are of **rego4k only**: each read of the input with its exact path, and each value of the output
  document.

`Explanation` gives the forms of `opa eval --explain`: `FULL`, `NOTES`, `FAILS` and `DEBUG`, with **OPA's text**.

```kotlin docs-queries-trace
```

For a viewer who deletes, the explanation shows `Index data.authz.allow (matched 0 rules, early exit)`. The **rule
index** of OPA finds that no rule of `allow` can match the input, so only the **default rule** gives a value, `false`.

The [debugger](/docs/debugger/) uses the events of rego4k to show the part of the input that each step reads.
