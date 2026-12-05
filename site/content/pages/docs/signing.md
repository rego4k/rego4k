# Signed decisions and inputs

A signed decision proves which policy gave which output for which input, and when.

The decision is an [in-toto](https://in-toto.io/) **statement**, the format of in-toto for a signed claim about an
artifact. It is in a [DSSE](https://github.com/secure-systems-lab/dsse) **envelope**, a standard format for signed data.
[cosign](https://docs.sigstore.dev/cosign/), the signing tool of the [Sigstore](https://www.sigstore.dev/) project, can
**verify** it.

The **predicate type** is [`https://rego4k.dev/decision/v2`](/decision/v2/). [Signed decisions](/signed-decisions/)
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

- the **SHA-256 hashes** of the policy, the policy source, the input and the data;
- the **values** of the input, the data or the policy source, if the signer includes them (see
  [The values of a signed decision](#the-values-of-a-signed-decision));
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
output is different. If the decision includes a value, the auditor gives `null` for that item, and `reproduce` uses
the included value.

```kotlin docs-signing-verify
```

Only a decision that called **no impure builtin** can be reproduced. A `DecisionSigner` with `pure = true` does not
sign an impure decision.

The **decision server** does not sign an impure decision either, unless it has `dangerouslySignImpureDecisions = true`.
Then an auditor **cannot find a wrong output**, for example after another service gave a false response to `http.send`.
Turn it on only if the readers of the decisions trust the server and those services.

## The values of a signed decision

By default, a signed decision holds only the **SHA-256** of the input, the data and the policy. The signer can also
**include the value** of each item, next to its SHA-256. Then a reader has the facts of the decision without access to
the system that made it.

- `DecisionSigner.sign(..., include = setOf(Inclusion.INPUT, Inclusion.POLICY))` includes the **input** and the
  **policy source**, the `.rego` files and the `.manifest` of the bundle. `Inclusion.DATA` includes the **data** that
  the query got.
- The **verifier** computes the SHA-256 of each included value again. If it is not the SHA-256 in the decision, the
  verification fails.
- A decision with all three values **reproduces itself**: `decision.reproduce(null, rego, null, null)`.

A **decision server** chooses what a request can ask for with `Inclusions`. A request asks with the query parameter
`include`, for example `?include=input,policy`. A request for an item that the server does not allow gets 400 with
the code `invalid_parameter`. By default, the server includes no values.

| Option of `Inclusions` | Flag of `rego4k run --server` | What a request can ask for |
|---|---|---|
| `allowInputInAttestations` | `--allow-input-in-attestations` | the **input**. The caller sent it, so the caller learns nothing new. |
| `dangerouslyAllowPolicyInAttestations` | `--dangerously-allow-policy-in-attestations` | the **policy source** |
| `dangerouslyAllowDataInAttestations` | `--dangerously-allow-data-in-attestations` | the **data** |
| `default` | `--include-in-attestations` | the values of a request with no parameter `include` |

The two **dangerous** options show a part of the bundle to more people:

- **`dangerouslyAllowPolicyInAttestations`.** Each caller of the route, and each system that later reads a decision,
  sees the **whole policy**: its rules, its exceptions, and each name, limit or address in the Rego. Some teams keep
  their Rego confidential. Turn it on only if the policy has nothing confidential, for example an open-source policy or
  a demo.
- **`dangerouslyAllowDataInAttestations`.** Each caller of the route, and each system that later reads a decision,
  sees **all of the data**: for example the lists of users, the limits, and the keys or tokens in the data files. A
  caller can ask for a decision only to read the data. Turn it on only if each caller may see all of the data, or if
  the data holds nothing secret.

`rego4k sign-decision --include input,policy` includes the values in a decision of the command line. The data and the
policy source need the same dangerous flags. `rego4k reproduce-decision` needs no `-b` and no `-i` for the values that
the decision includes.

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
