# Builtins: pure, provided and impure

Some builtins always return the same output for the same input. Others read the time, make a random number or call
another server, so the same question can have a different answer tomorrow. rego4k takes this distinction seriously, and
each builtin has to declare which kind it is.

This page explains the three kinds and what you can do with them. It also covers how rego4k handles JSON, YAML and
`http.send`.

## The engine has no builtins of its own

In Rego, even the operators are builtins: `a + b` is a call of `plus(a, b)`. So rego4k's core treats them all in the
same way, and it comes with none of its own, not even `==` or `+`.

You choose which ones to give your engine, as a **`Builtins`** value:

```kotlin builtins-sets
```

You can also give it **fewer builtins**, if you want to limit what a policy can do. `Builtins.only` keeps the ones with
the names you give it. A shaken bundle is a good source of names, because it lists the builtins that its rules can call
(see [`rego4k-bundles-core`](/docs/modules/#rego4k-bundles-core)):

```kotlin builtins-only
```

OPA's standard library has no special privileges here.
[`rego4k-builtins-stdlib-pure`](/docs/modules/#rego4k-builtins-stdlib-pure) only uses the public API of core, so a
builtin of your own can do everything that a standard one can.

If you don't like how a standard builtin works, add your own with the same name. The later one replaces the earlier one.

## A builtin is pure, provided or impure

Take a look at these three rules. None of them depend only on the input:

```rego builtins-kinds-rules
```

**The time.** A year after the decision, an auditor evaluates `expired` again with the same token. It's `true`, even
though the token was valid on the day. But if we recorded the time of the decision, we can give the query that time
again, and the auditor gets the result of that day.

**The time zone data.** `late` has a similar problem. In 2022, Mexico stopped daylight saving time, so the rules of
`America/Mexico_City` changed in the next release of the data. The runtime can't give us the old data again, but it can
record the **version** it read, for example `2026e`. An auditor with the same version gets the same result. An auditor
with another version at least knows why the result can be different.

**Randomness.** `ticket` is different. You might think we could record the random seed, but the values that come from a
seed depend on the algorithm and on the order of the calls. A new version of rego4k or of the JVM can change both.

**The network** is different too. `http.send` calls another server, and we can't make that server give the same answer
again tomorrow.

So there are three kinds of builtin. The kind is a Kotlin type, so you can see it in the code:

- **`Builtin.Pure`** depends only on its arguments. For example `count`, `sprintf`, `regex.match`,
  `time.parse_rfc3339_ns`, `io.jwt.verify_rs256` and `trace`. `test.sleep` waits, but it does not change a result.
  `json.verify_schema` and `json.match_schema` are pure too: [OPA](https://www.openpolicyagent.org/) can fetch a remote
  schema, but rego4k reads only a `$ref` in the same schema.
- **`Builtin.Provided`** also reads a value that the runtime provides. The query records each value that it reads, and
  the runtime can give the value again:
  - **the time of the query:** `time.now_ns`, and the expiry checks of `io.jwt.decode_verify`,
    `crypto.x509.parse_and_verify_certificates` and `crypto.x509.parse_and_verify_certificates_with_options`;
  - **the time zone data and the local zone:** `time.parse_ns`, `time.date`, `time.clock`, `time.weekday`,
    `time.format`, `time.add_date` and `time.diff` with a named zone, with `"Local"`, or with a zone abbreviation such
    as `MST`. OPA looks for a zone abbreviation in the local zone;
  - **the runtime:** `opa.runtime`.
- **`Builtin.Impure`** reaches outside the query, so a new call can give a new result. A record of its calls can give
  the same results again (see [the record of impure calls](/decision/v3/#the-record-of-impure-calls)):
  - **randomness:** `rand.intn`, `uuid.rfc4122`, and the `ES*` and `PS*` signatures of `io.jwt.encode_sign` and
    `io.jwt.encode_sign_raw`, because these signatures use a random value. The `HS*`, `RS*` and `EdDSA` signatures are
    the same each time, so they are pure;
  - **the network:** `http.send` and `net.lookup_ip_addr`.

Each kind is in its own **module**, so you can tell from your dependencies which kinds your application uses:

```kotlin builtins-kinds
```

Some builtins only need a provided value for some arguments, and **`Builtins.Pure.stdlib(regex)`** has a pure version of
those. For example, `time.date(0)` and `time.parse_ns("RFC3339", "2026-01-15T09:00:00+02:00")` work, because UTC and a
fixed offset don't need any time zone data. But `time.date([0, "Europe/Paris"])` does, so it fails with `time zone
"Europe/Paris" needs the time zone data: add Builtins.Provided.stdlib`.

### Choosing the provided values

In a test, you'll want to fix the provided values, and you can do this by passing them to **`Rego`**:

```kotlin builtins-providers
```

The time zone data is the exception. It comes from the JVM, so a `Rego` can't replace it. We record its version exactly
as the JVM reports it (`ZoneRulesProvider.getVersions`), because that tells you which rules the query used. This version
doesn't cover the zone abbreviations, which come from the files of the host, as they do in Go.

### What the kinds protect you from

The kinds **protect you from mistakes**. A pure builtin gets a **`PureBuiltinContext`**, which has no time and can only
call other pure builtins. And `Builtins` **rejects** a pure builtin that declares a call of `time.now_ns`
(`Builtin.calls`).

But they can't protect you from someone who wants to break them. **Nothing can stop** a pure builtin that reads the
clock of the JVM on purpose.

## The results are the same as OPA's

Many teams test their policies with `opa test`, and those tests should tell them something about production. So a policy
must give the **same decision** in rego4k as it does in OPA.

To make that work, we copy the behaviour of Go and OPA wherever a policy can see it:

- **Arithmetic** is exact for integers, and copies Go's `big.Float` for other numbers.
- **`sprintf`** copies Go's `fmt`, the **time builtins** copy Go's time layouts, and the **URL builtins** copy Go's
  `net/url`.
- **Error messages** are OPA's, because builtins show them and the conformance tests check them.

We check this with OPA's **conformance suite**. `./gradlew test` downloads it and runs all of its cases, with the full
library `Builtins.stdlib(Re2Engine)`.

If you leave out `Builtins.Provided.stdlib` and `Builtins.Impure.stdlib`, you won't get OPA's result for everything.
Where it depends on the time, the time zone data or randomness, a pure builtin fails instead (see [A builtin is pure,
provided or impure](/builtins/#a-builtin-is-pure-provided-or-impure)).

## A query result can be reproduced

### The problem: the same question, a different answer

Six months after a decision, an **auditor** asks you why the policy allowed Alice to read a document. You still have the
policy, the input and the data of that day, so you evaluate the query again. Now the policy says no.

There's nothing wrong with the policy. It's just that the query read something that isn't in the input:

```rego builtins-same-question
```

**Tests** have the same problem. A test of `token_valid` passes today, and fails next month when the token in the test
has expired. It hasn't found a bug. It just ran on a different day.

### Some inputs can be given again, and some cannot

**The time** of a query is really an input, like `input` itself. If you give the query a fixed time, `time.now_ns` gives
the same value each time, and `token_valid` is reproducible. OPA already does half of this: all the calls of
`time.now_ns` in one query give the same value.

**The time zone data** that `working_hours` reads can't be given again, but the query can record its version. **The
local zone** of `"Local"` and the value of **`opa.runtime`** are like the time, and the runtime can give them again.
These are the **provided values**.

**The network** can't help us. The rota server that `on_call` asks might give a different body tomorrow. And
**randomness** can't either: `uuid.rfc4122` gives a different UUID in each query.

### The query records the provided values that it read

You don't have to work out which values a query depends on. **`Prepared.result`** gives you the **solutions**, the
**provided values** that the query read, and whether it called an **impure builtin**. If it didn't read a value, that
value is null:

```kotlin reproduced-result
```

To test `token_valid`, use a `Rego` with a **fixed time** (`clock = InstantSource.fixed(...)`), and the test will pass
on any day. The x509 builtins use that time too when they verify a certificate.

### The conclusion: what to store

If a query called no impure builtin, you can reproduce its result later, as long as you store:

- the **version of the policy**, for example the hash of its bundle (see `Bundle.hash`)
- the **input** and the **data** that the query got
- the **provided values** that the query read: the time, the version of the time zone data, the local zone and the
  runtime
- the **version of rego4k** and of its builtins, because a fix can change a result

With these, the auditor gets the same answer six months later. If the auditor's JVM has **other time zone data**,
`Decision.reproduce` refuses, and tells them which version the decision read.

That's a lot to keep track of, so [signed decisions](/signed-decisions/) store all of it for you, and sign it.

## Documents are Values. JSON is at the edge

The engine doesn't read your application's JSON. It works on **`Value`s**: `Null`, `Bool`, `Num` (an exact
`BigDecimal`), `Str`, `Arr`, `Obj` and `SetV`. You convert your documents **at the edge** of the application.

You probably already have a favourite JSON library, and you can keep it.
[`rego4k-http4k-json`](/docs/modules/#rego4k-http4k-json) does the conversion for any `Json` of
[http4k](https://www.http4k.org/), a Kotlin library for HTTP. http4k already has an adapter for **Moshi, Kondor, Gson
and others**, so we didn't need to write them all again, and you'll get any that they add in the future.

**JSON text inside a policy** is a different matter. Rego reads and writes JSON text in `json.unmarshal`,
`json.marshal`, JWTs, `http.send` and AWS signatures. For these, core has its own **`JsonReader`** and **`JsonWriter`**.
They copy Go's `encoding/json`: the exact numbers, the error messages, the escapes, the sorted keys, and the exact bytes
that a signature covers.

We decided **not to let you put your own JSON library** behind these builtins, because then the meaning of a policy
would depend on how the engine is configured. For example, `json.is_valid` could accept JSON that OPA rejects, and Moshi
would change `9007199254740993` to a `Double`. In an authorization engine, that's a **security problem**.

If you really need different behaviour, you can replace one builtin by name. That way, everyone can see that you did it.

## YAML is optional

The JDK has no YAML parser, so YAML support needs an external library. Many applications never use YAML, so only
[`rego4k-builtins-yaml`](/docs/modules/#rego4k-builtins-yaml) depends on one. It gives you the **`yaml.*` builtins**.

Two other parts of rego4k use **`yaml.unmarshal`** if the engine has it:

- The **parser** uses it to read `# METADATA` annotations. Without it, a `# METADATA` block is a parse error that tells
  you to add [`rego4k-builtins-yaml`](/docs/modules/#rego4k-builtins-yaml), so your annotations can't silently
  disappear.
- **`http.send`** uses it to decode YAML responses. Without it, the body isn't decoded.

If your policies have `# METADATA` blocks but never read them, you can **parse them as comments** and do without YAML:

```kotlin metadata-comments
```

You have to ask for this, because a policy that does read its annotations gives a different result without them:
`rego.metadata.rule()` gives `{}`, and `rego.metadata.chain()` gives no annotations. OPA's parser has the same option
(`ProcessAnnotation`).

Annotations have **no other effect** in rego4k. The compiler doesn't use their `schemas`, and tree shaking keeps a block
as a comment.

## `http.send` can run on an http4k `HttpHandler`

The `http.send` of `Builtins.Impure.stdlib` uses **`java.net.http`**, which makes real requests. If you want more
control, [`rego4k-builtins-http4k-send`](/docs/modules/#rego4k-builtins-http4k-send) has a replacement that sends each
request to an http4k **`HttpHandler`** that you give it.

In a **test**, that handler can be a function in the same process, so you don't need a network. In **production**, it
can be an http4k client with your own filters, for example for authentication, time-outs and metrics:

```kotlin http-send-handlers
```

If your engine also has `Builtins.Impure.stdlib`, add this one **after it**, so that it replaces the standard builtin.
It's still impure, so a pure `Rego` rejects it.

The results are the **same as OPA's**, but TLS and time-outs are up to your handler. See the [README of
`rego4k-builtins-http4k-send`](modules/builtins/http4k-send/README.md).
