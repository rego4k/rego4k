# Signed decisions and inputs

A signed decision proves which policy gave which output for which input, and when.

The decision is an [in-toto](https://in-toto.io/) **statement**, the format of in-toto for a signed claim about an
artifact. It is in a [DSSE](https://github.com/secure-systems-lab/dsse) **envelope**, a standard format for signed data.
[cosign](https://docs.sigstore.dev/cosign/), the signing tool of the [Sigstore](https://www.sigstore.dev/) project, can
**verify** it.

The **predicate type** is [`https://rego4k.dev/decision/v1`](/decision/v1/). [Signed decisions](/signed-decisions/)
explains why and when to sign.

| Module | What it holds |
|---|---|
| [`rego4k-signing-signer`](/docs/modules/#rego4k-signing-signer) | `DecisionSigner`, `SigningKey`, `InputSigner` and `Decision.reproduce`. It needs the engine and the bundles. |
| [`rego4k-signing-verifier`](/docs/modules/#rego4k-signing-verifier) | `DecisionVerifier`, `Trust` and the format of a decision. It has no engine, for a system that only receives decisions. |
| [`rego4k-server-signing`](/docs/modules/#rego4k-server-signing) | `SignedDecisions.module`: the routes `/v1/signed/data/...` of the decision server. |

## Sign a decision

A `SigningKey` is a **private key**, its **key ID**, and the **certificate chain** of its public key.

`DecisionSigner` evaluates an entrypoint of a bundle and signs the decision.

- `signed.envelope` is the **DSSE envelope**, for the audit log.
- `signed.decision` is the **decision**.

The decision holds:

- the **SHA-256 hashes** of the policy, the input and the data;
- the **time**;
- the **provided** values that the query read;
- the **principal** that sent the input.

```kotlin docs-signing-sign
```

## Verify and reproduce a decision

`DecisionVerifier` verifies the signature with a `Trust`, and gives the decision. A `Trust` is one of these:

- the **certificates of the authorities** (`Trust.Authorities`);
- the **public keys** by key ID (`Trust.Keys`).

An **auditor** with the bundle, the input and the data can also **evaluate the query again** at the time of the
decision, with the recorded provided values, and compare the output. `reproduce` throws a `DecisionException` if the
output is different.

```kotlin docs-signing-verify
```

Only a decision that called **no impure builtin** can be reproduced. A `DecisionSigner` with `pure = true` does not
sign an impure decision.

## Sign an input

An **upstream** system can sign the input that it sends to the decision server, for one entrypoint. Then the decision
holds the **signed input**, and the server can prove that the upstream sent this input.

`InputSigner` signs the input with the **time of its clock** and a **new random id**.

```kotlin docs-signing-input
```

The README of [`rego4k-signing-verifier`](/docs/modules/#rego4k-signing-verifier) has the **format** of a signed decision
and of a signed input, and how to **verify** them with cosign.

The README of [`rego4k-server-signing`](/docs/modules/#rego4k-server-signing) explains how the server names the
**principal** and checks the signed inputs.
