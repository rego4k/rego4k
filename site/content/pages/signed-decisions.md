# Signed decisions

When another system acts on a decision of your policy, it has to trust that the decision really came from that policy.
rego4k can sign each decision, so that anyone who trusts your key can check which policy gave which output.

The format is an [in-toto](https://in-toto.io/) Statement in a [DSSE](https://github.com/secure-systems-lab/dsse)
envelope. in-toto is a format for software attestations, and DSSE is a simple envelope for signatures. If you want to
parse one yourself, [the format of a signed decision](/decision/v3/) has all the details.

## What a signed decision holds

Someone who reads a decision later should be able to prove **which policy** gave **which output** for **which input**,
and **when**. So [`rego4k-signing-signer`](/docs/modules/#rego4k-signing-signer) signs:

- the **output**
- the **query** or the **entrypoint**
- the **timestamp**
- the **principal** that sent the input
- the **SHA-256** of the input, of the data and of the policy source
- the **hash of the bundle** (`Bundle.hash`)
- the **provided values** that the query read, like the time
- whether the query called an **impure builtin**
- the **version of rego4k**

You can also include the **values** of the input, the data and the policy source. The decision can then reproduce
itself, without anyone having to find the original files. See [The values of a signed
decision](/docs/signing/#the-values-of-a-signed-decision).

```kotlin sign-and-verify
```

### Why an in-toto Statement

We compared three formats: a JWS, as in bundle signing, a plain DSSE envelope, and an in-toto Statement in a DSSE
envelope.

We chose the last one because it's the format of software attestations. If you already have tools that verify and store
attestations, they'll work for decisions too. For example, [cosign](https://docs.sigstore.dev/cosign/), the signing tool
of the Sigstore project, can verify a signed decision with its public key, and check the digest of the input.

DSSE is also a safe choice. It has no algorithm field that you'd have to trust, and it signs the payload together with
its type.

### Keys and certificates

Decisions use the same keys and the same 13 algorithms as bundle signing
([`rego4k-signing-utils`](/docs/modules/#rego4k-signing-utils)). The input and the data are hashed in the canonical JSON
form that bundle signing uses for a structured file.

You don't need to give every receiver the public key of every signer. The envelope names the key with `keyid`, and each
signature holds the **certificate chain** of its key (`x5c`, as in a JWS). So a verifier only needs the **certificate of
an authority** that it trusts, and it checks the chain at the timestamp of the decision.

### Reproducing a decision

`Decision.reproduce` evaluates the query again, and checks that it gets the same output. This can't work for every
decision. If the query called an impure builtin, like `http.send`, nobody can promise the same result, so `reproduce`
refuses. It also refuses if your JVM has another version of the time zone data than the one that the decision read.

If you never want to sign a decision that can't be reproduced, set `pure = true` in `SigningSettings` (either as the default on `Signing`, or per bundle with `signing.decision(bundle) { it.copy(pure = true) }`).

### Signed inputs

Sometimes it isn't enough to trust the policy, because the input came from somewhere else. An **upstream system** can
sign the input it sends you with its own key (`InputSigner`), and your signed decision will then hold that **signed
input**.

This means one verifier can check the **whole chain**: the upstream signed this input, and this policy gave this output
for it. "The chain of authority" in the README of [`rego4k-signing-verifier`](/docs/modules/#rego4k-signing-verifier)
explains how.

A system that only **receives** decisions needs only
[`rego4k-signing-verifier`](/docs/modules/#rego4k-signing-verifier).

## Signed decisions on the server

If your callers use HTTP, [`rego4k-server-signing`](/docs/modules/#rego4k-server-signing) adds a route to the decision
server: `POST /v1/signed/data/{path}`. It works like the Data API of [OPA](https://www.openpolicyagent.org), but it
signs each decision for the **principal** of the caller.

The caller can't know the **provided values** before the query runs. So each signed decision includes them, and the
signature covers them. If you need them without a signature, the plain Data API of our server returns them with
`provided=true`.

[Build a decision server](/guides/server/) shows how to set it up.
