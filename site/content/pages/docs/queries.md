# Queries and results

Once you've compiled your policies, you can ask them questions. A query is just Rego text, for example
`data.authz.allow`, or `x := data.authz.reasons; count(x) > 0`.

## The forms of a result

Sometimes you want a yes or a no, and sometimes you want every solution. So a compiled policy (`Rego.Policy`) has a few
functions that evaluate a query, and they differ in what they give you back:

| Function | The result | Use it for |
|---|---|---|
| `allowed(query, input, data)` | `true` only if the query has one solution with no bindings, and its value is `true` | A decision, as `ResultSet.Allowed()` of OPA's Go API. |
| `eval(query, input, data)` | The value of the single expression, or `null` if it is undefined | Any other value, for example a set of reasons. |
| `query(query, input, data)` | One map of the bindings of the vars for each solution | A query with vars, for example `some x in data.users`. |
| `prepare(query)` | A `Prepared` query, parsed and compiled one time | A query that the application evaluates for each request. |

```kotlin docs-queries-forms
```

Don't use `query` for a **decision** and count the solutions. As in [OPA](https://www.openpolicyagent.org), a query with
one expression and no vars has a solution even when the value is `false`: `1 == 2` gives one solution with no bindings.

## The result of a prepared query

If you need to know more than the answer, `Prepared.result` gives you a `QueryResult` with:

- the **solutions**
- the **value** of each expression
- the **provided** values that the query read, like the time
- whether it called an **impure** builtin

```kotlin docs-queries-result
```

You can also tell it which **time**, **local zone** and **runtime** to use. So if a query read the time, you can
evaluate it again later with the same time, and get the same result.

[A builtin is pure, provided or impure](/builtins/#a-builtin-is-pure-provided-or-impure) has more on the provided
values. If an auditor needs to reproduce your results, have a look at [signed decisions](/docs/signing/).

## Errors

A `RegoException` means that something didn't **parse** or **compile**, or that its **evaluation** failed, for example
because a complete rule has two different values. It has the **code and the message of OPA**, and its `location` tells
you the **module** and the **line**.

An error in a **builtin** is different. As in OPA, it only makes the call **undefined**, and the query carries on. If
you'd rather stop there, use `strictBuiltinErrors = true`.

```kotlin docs-queries-errors
```

## The budget of an evaluation

A policy can loop for a long time, or make a very large value with something as short as `numbers.range(1, 1000000000)`.
That might be fine if you wrote the policy yourself. But if you don't trust the people who write your policies or
queries, give each evaluation a **budget**.

```kotlin docs-queries-budget
```

`Budget(time, steps)` limits how long an evaluation can take, and how many **steps** it can use. Each body, each item of
an iteration and each call is one step. A builtin that makes a large result also spends a step for each item or
character, before it makes it.

An evaluation that goes over its budget stops with **OPA's error** for a cancelled query: the code `eval_cancel_error`
and the message `caller cancelled query execution`.

You can give the budget to `Rego` for all its queries, or to `Prepared.result` for just one. If somebody else made the
`Rego`, wrap it in `BudgetedRego(rego, budget)`. There's no limit by default (`Budget.UNLIMITED`).

If your server evaluates other people's policies, set both limits. A time limit on its own doesn't protect your
**memory**, because a builtin can use all of it before the time is up.

## The trace of a query

When you want to know how a policy got to its answer, give `query` or `Prepared.result` a `Tracer`. It gets a
`TraceEvent` for each step of the evaluation.

Most of these are the **events of OPA's trace**, in OPA's order: `Enter`, `Exit`, `Eval`, `Redo`, `Fail`, `Unify`,
`Index` and `Note`. Some are **rego4k only**: each read of the input with its exact path, and each value of the output
document. The [debugger](/docs/debugger/) uses these to show you what each step reads.

If you'd like to read the trace as text, `Explanation` has the forms of `opa eval --explain`: `FULL`, `NOTES`, `FAILS`
and `DEBUG`.

```kotlin docs-queries-trace
```

For a viewer who tries to delete something, this shows `Index data.authz.allow (matched 0 rules, early exit)`. OPA's
**rule index** has worked out that no rule of `allow` can match the input, so you get the value of the **default rule**,
`false`.
