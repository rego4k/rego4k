# Builtins

An engine has only the builtins that you give it. Operators such as `==`, `+` and `in` are builtins too.

A set of builtins is a [`Builtins`](decl:Builtins) value, and `+` **adds** two sets. If two sets have a builtin with the same name, the
builtin of the set on the **right** replaces the other.

## The sets of OPA's library

| Set | Module | What it holds |
|---|---|---|
| `Builtins.stdlib(regex)` | [`rego4k-builtins-stdlib`](/docs/modules/#rego4k-builtins-stdlib) | All the sets below, except `Builtins.httpSend(handler)`. |
| `Builtins.Pure.stdlib(regex)` | [`rego4k-builtins-stdlib-pure`](/docs/modules/#rego4k-builtins-stdlib-pure) | The pure builtins of OPA's standard library, without `yaml.*`, with the regex engine `regex`. |
| `Builtins.Provided.stdlib` | [`rego4k-builtins-stdlib-provided`](/docs/modules/#rego4k-builtins-stdlib-provided) | `time.now_ns`, the `time.*` builtins with the time zone data, the expiry checks of JWTs and certificates, and `opa.runtime`. |
| `Builtins.Impure.stdlib` | [`rego4k-builtins-stdlib-impure`](/docs/modules/#rego4k-builtins-stdlib-impure) | `http.send`, `net.lookup_ip_addr`, `rand.intn`, `uuid.rfc4122`, and the `ES*` and `PS*` signatures of a JWT. |
| `Builtins.yaml` | [`rego4k-builtins-yaml`](/docs/modules/#rego4k-builtins-yaml) | The `yaml.*` builtins. The parser uses `yaml.unmarshal` for `# METADATA` blocks. |
| `Builtins.httpSend(handler)` | [`rego4k-builtins-http4k-send`](/docs/modules/#rego4k-builtins-http4k-send) | `http.send` on an http4k `HttpHandler`. |

Each module is a **dependency that you choose**, so an application gets only the code and the dependencies of the
builtins that it uses.

The pure builtins need a **regex engine**, because some of them compile a regex:

- **`Re2Engine`** of [`rego4k-builtins-re2`](/docs/modules/#rego4k-builtins-re2) gives the regex behaviour of
  [OPA](https://www.openpolicyagent.org).
- **`JavaRegexEngine`** of [`rego4k-builtins-stdlib-pure`](/docs/modules/#rego4k-builtins-stdlib-pure) uses
  `java.util.regex`. It needs no dependency, but it differs from OPA in syntax, in semantics and in running time (see
  [Regex with `java.util.regex`](/divergences/#regex-with-javautilregex)).

## Pure, provided and impure

Each builtin has one of three kinds:

- `Builtin.Pure` depends only on its **arguments**, for example `count` and `sprintf`.
- `Builtin.Provided` also depends on a **value that the runtime gives**: the time of the query, the time zone data, the
  local zone or the runtime. The engine **records** each value that the builtin reads, so it can give the value again.
- `Builtin.Impure` depends on something that the runtime **cannot give again**, for example the network or randomness.

A query that calls only pure and provided builtins can be **reproduced** from its input, its data and the provided
values. `Rego(..., pure = true)` **rejects** each impure builtin. See
[A builtin is pure, provided or impure](/builtins/#a-builtin-is-pure-provided-or-impure).

## A builtin of your own

A builtin of your own uses the **same API** as the builtins of OPA's library. Give it:

- a **name**;
- a **type** (or a number of arguments of any type);
- a **function**.

The function gets the **arguments** as values, and gives a value, or `null` for an **undefined** result. A
`BuiltinException` gives an **error**, as in OPA.

```kotlin docs-builtins-own
```

The **type checker** of the compiler examines each call with the type, so a wrong argument is a **compile error**, as
in OPA.

A **provided** builtin gets a `ProvidedBuiltinContext`. It reads the time of the query from the context, and the
context **records** the read:

```kotlin docs-builtins-provided
```

## Only the builtins that a bundle needs

**Tree shaking** of a bundle gives the builtins that its entrypoints can call. `only` **keeps** these builtins of a
set. Then the engine cannot call any other builtin, for example `http.send`:

```kotlin docs-builtins-only
```

## `http.send` on an http4k handler

`Builtins.httpSend(handler)` sends each request of a policy to an [http4k](https://www.http4k.org) `HttpHandler`, with
the **results of OPA**.

- In **production**, give an http4k client with your filters for authentication, time-outs and metrics.
- In a **test**, give a handler in memory. See [Tests of Rego](/docs/testing/#httpsend-in-a-test).

The **README** of each builtins module has the details. For example:

- the differences of `java.util.regex` from RE2 in [`rego4k-builtins-stdlib-pure`](/docs/modules/#rego4k-builtins-stdlib-pure);
- the rules of `http.send` in [`rego4k-builtins-http4k-send`](/docs/modules/#rego4k-builtins-http4k-send).
