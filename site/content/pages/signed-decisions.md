# Signed decisions

rego4k can sign each decision of a policy, so that another system can verify which policy gave which output.

The **format** is an [in-toto](https://in-toto.io/) Statement in a [DSSE](https://github.com/secure-systems-lab/dsse)
envelope, with the predicate type `https://rego4k.dev/decision/v2`. in-toto is a framework and a format for software
attestations. DSSE is a simple envelope format for signatures. See [The format of a signed decision](/decision/v2/).

## What a signed decision holds

A reader must be able to prove **which policy** gave **which output** for **which input**, and **when**.
[`rego4k-signing-signer`](/docs/modules/#rego4k-signing-signer) signs the output of a query.

A signed decision holds these items:

- the **output**;
- the **timestamp**;
- the **provided values** that the query read;
- the **hash of the bundle** (`Bundle.hash`);
- the **SHA-256** of the input, of the data and of the policy source;
- optionally, the **values** of the input, the data and the policy source. Then the decision can reproduce itself (see
  [The values of a signed decision](/docs/signing/#the-values-of-a-signed-decision));
- the **query** or the **entrypoint**;
- the **principal** that sent the input;
- the **version of rego4k**;
- whether the query called an **impure builtin**.

```kotlin sign-and-verify
```

The input and the data are hashed in the **canonical JSON form** that bundle signing hashes for a structured file. A
decision uses the **same keys** and the **same 13 algorithms** as bundle signing
([`rego4k-signing-utils`](/docs/modules/#rego4k-signing-utils)).

We compared three formats:

- a **JWS** (as in bundle signing);
- a **DSSE envelope**;
- an **in-toto Statement in a DSSE envelope**.

We chose the **in-toto Statement in a DSSE envelope**. It is the format of software attestations, so a team can
verify and store decisions with the tools that it uses for its other attestations.

For example, [cosign](https://docs.sigstore.dev/cosign/), the signing tool of the Sigstore project, verifies a signed
decision with its public key, and checks the digest of the input.

**DSSE** has no algorithm field to trust, and it signs the payload with its type. The envelope names the key with
**`keyid`**. Each signature holds the **certificate chain** of its key (`x5c`, as in a JWS).

Thus a verifier needs only the **certificate of an authority** that it trusts. It checks the chain at the timestamp of
the decision.

Only the output of a query that called **no impure builtin** can be reproduced:

- A `DecisionSigner` with **`pure = true`** does not sign an impure decision.
- **`Decision.reproduce`** refuses an impure decision.
- `Decision.reproduce` also refuses a decision that read **another version of the time zone data**.

See the READMEs of [`rego4k-signing-signer`](/docs/modules/#rego4k-signing-signer) and
[`rego4k-signing-verifier`](/docs/modules/#rego4k-signing-verifier). A system that **only receives decisions** needs only
[`rego4k-signing-verifier`](/docs/modules/#rego4k-signing-verifier).

An **upstream system** can also sign the input that it sends, with its own key (`InputSigner`). Then the signed
decision holds the **signed input**.

One verifier checks the **whole chain**: the upstream signed this input, and this policy gave this output for it. See
"The chain of authority" in the README of
[`rego4k-signing-verifier`](/docs/modules/#rego4k-signing-verifier).

## Signed decisions on the server

[`rego4k-server-signing`](/docs/modules/#rego4k-server-signing) adds a route to the decision server, like [OPA](https://www.openpolicyagent.org)'s. The route
signs each decision for the **principal** of the caller: `POST /v1/signed/data/{path}`. Another system verifies it
with only the **certificate of an authority**.

The caller does not know the **provided values** before the query. Thus each signed decision gives them, and the
signature covers them. The plain **Data API** of the server gives them with `provided=true`. See
[Build a decision server](/guides/server/).
