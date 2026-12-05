# Builtins

An engine only has the builtins that you give it. That includes the operators: `==`, `+` and `in` are builtins too.

You pass them as a [`Builtins`](decl:Builtins) value, and you can **add** two sets together with `+`. If both have a
builtin with the same name, the one on the **right** wins.

## The sets of OPA's library

We've split up OPA's library, so that your application only gets the code and the dependencies of the builtins that it
uses. If you don't mind having everything, use the first one:

| Set | Module | What it holds |
|---|---|---|
| `Builtins.stdlib(regex)` | [`rego4k-builtins-stdlib`](/docs/modules/#rego4k-builtins-stdlib) | All the sets below, except `Builtins.httpSend(handler)`. |
| `Builtins.Pure.stdlib(regex)` | [`rego4k-builtins-stdlib-pure`](/docs/modules/#rego4k-builtins-stdlib-pure) | The pure builtins of OPA's standard library, without `yaml.*`, with the regex engine `regex`. |
| `Builtins.Provided.stdlib` | [`rego4k-builtins-stdlib-provided`](/docs/modules/#rego4k-builtins-stdlib-provided) | `time.now_ns`, the `time.*` builtins with the time zone data, the expiry checks of JWTs and certificates, and `opa.runtime`. |
| `Builtins.Impure.stdlib` | [`rego4k-builtins-stdlib-impure`](/docs/modules/#rego4k-builtins-stdlib-impure) | `http.send`, `net.lookup_ip_addr`, `rand.intn`, `uuid.rfc4122`, and the `ES*` and `PS*` signatures of a JWT. |
| `Builtins.yaml` | [`rego4k-builtins-yaml`](/docs/modules/#rego4k-builtins-yaml) | The `yaml.*` builtins. The parser uses `yaml.unmarshal` for `# METADATA` blocks. |
| `Builtins.httpSend(handler)` | [`rego4k-builtins-http4k-send`](/docs/modules/#rego4k-builtins-http4k-send) | `http.send` on an http4k `HttpHandler`. |

Some of the pure builtins compile a regex, so you have to choose a **regex engine** for them:

- **`Re2Engine`** of [`rego4k-builtins-re2`](/docs/modules/#rego4k-builtins-re2) behaves like
  [OPA](https://www.openpolicyagent.org). This is the safe choice.
- **`JavaRegexEngine`** of [`rego4k-builtins-stdlib-pure`](/docs/modules/#rego4k-builtins-stdlib-pure) uses
  `java.util.regex`. You don't need another dependency, but it differs from OPA in syntax, in semantics and in running
  time (see [Regex with `java.util.regex`](/divergences/#regex-with-javautilregex)).

## Pure, provided and impure

Each builtin has one of three kinds:

- `Builtin.Pure` depends only on its **arguments**, for example `count` and `sprintf`.
- `Builtin.Provided` also depends on a **value that the runtime gives**: the time of the query, the time zone data, the
  local zone or the runtime. The engine **records** each value that the builtin reads, so it can give the value again.
- `Builtin.Impure` **reaches outside the query**, for example the network or randomness, so a new call can give a new
  result. A **record** of its calls can give the same results again.

If a query only calls pure and provided builtins, you can **reproduce** its result later from its input, its data and
the provided values. To make sure that you always can, use `Rego(..., pure = true)`, which **rejects** every impure
builtin.

[A builtin is pure, provided or impure](/builtins/#a-builtin-is-pure-provided-or-impure) explains the reasons behind
this.

## A builtin of your own

It's often easier to write a few lines of Kotlin than to express something in Rego. Your own builtins use the **same
API** as the ones in OPA's library. You need a **name**, a **type** (or just a number of arguments, if they can be of
any type) and a **function**:

```kotlin docs-builtins-own
```

The function gets its **arguments** as values, and returns a value, or `null` if the result is **undefined**. To report
an **error**, throw a `BuiltinException`.

The type is worth writing. The compiler checks each call against it, so a wrong argument is a **compile error**, as in
OPA.

If your builtin needs the time, make it a **provided** builtin. It then gets a `ProvidedBuiltinContext`, and when it
reads the time from there, the context **records** it:

```kotlin docs-builtins-provided
```

## Only the builtins that a bundle needs

If a policy never needs `http.send`, you might prefer an engine that can't call it. **Tree shaking** tells you which
builtins the entrypoints of a bundle can call, and `only` **keeps** just those:

```kotlin docs-builtins-only
```

## `http.send` on an http4k handler

`Builtins.httpSend(handler)` sends each request of a policy to an [http4k](https://www.http4k.org) `HttpHandler`, with
the **results of OPA**.

In **production**, this can be an http4k client with your own filters for authentication, time-outs and metrics. In a
**test**, it can be a handler in memory, so you don't need a server (see [Tests of
Rego](/docs/testing/#httpsend-in-a-test)).

For the exact rules of `http.send`, see the README of
[`rego4k-builtins-http4k-send`](/docs/modules/#rego4k-builtins-http4k-send).
