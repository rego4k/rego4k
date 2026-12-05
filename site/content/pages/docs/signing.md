# Signed decisions and inputs

A signed decision proves which policy gave which output for which input, and when. This page shows you how to make and
check them. If you're wondering whether you need them at all, start with [Signed decisions](/signed-decisions/).

We use formats that other tools already understand. The decision is an [in-toto](https://in-toto.io/) **statement**,
with the predicate type [`https://rego4k.dev/decision/v3`](/decision/v3/), in a
[DSSE](https://github.com/secure-systems-lab/dsse) **envelope**. So you can also **verify** it with
[cosign](https://docs.sigstore.dev/cosign/), the signing tool of the [Sigstore](https://www.sigstore.dev/) project.

| Module | What it holds |
|---|---|
| [`rego4k-signing-signer`](/docs/modules/#rego4k-signing-signer) | `Signing`, `SigningSettings`, `DecisionSigner`, `SigningKey`, `InputSigner` and `Decision.reproduce`. It needs the engine and the bundles. |
| [`rego4k-signing-verifier`](/docs/modules/#rego4k-signing-verifier) | `DecisionVerifier`, `Trust` and the format of a decision. It has no engine, for a system that only receives decisions. |
| [`rego4k-server-signing`](/docs/modules/#rego4k-server-signing) | `SignedDecisions.module`: the routes `/v1/signed/data/...` of the decision server. |

## Sign a decision

First you need a `SigningKey`: a **private key**, its **key ID**, and the **certificate chain** of its public key.
`Signing` wraps your `Rego` engine and `SigningKey`, and `signing.decision(bundle)` returns a `DecisionSigner` that evaluates an entrypoint of the bundle and signs the decision:

```kotlin docs-signing-sign
```

`signed.envelope` is the **DSSE envelope**, which you'd usually keep in an audit log. `signed.decision` is the
**decision** inside it, which has the output and:

- the **SHA-256 hashes** of the policy, the policy source, the input and the data
- the **values** of the input, the data or the policy source, if you include them (see [The values of a signed
  decision](#the-values-of-a-signed-decision))
- the **time**
- the **provided** values that the query read
- the **principal** that sent the input

## Verify and reproduce a decision

`DecisionVerifier` checks the signature and gives you the decision. You tell it who to believe with a `Trust`: either
the **certificates of the authorities** (`Trust.Authorities`), or the **public keys** by key ID (`Trust.Keys`).

A valid signature proves who signed the decision. An **auditor** might also want to know that the output is right. If
they have the bundle, the input and the data, they can **evaluate the query again** with the recorded time and provided
values. `reproduce` throws a `DecisionException` if the output is different.

```kotlin docs-signing-verify
```

If the decision includes the value of an item, the auditor can give `null` for it, and `reproduce` uses the included
value.

This only works if the query called **no impure builtin**. If you don't want to sign anything that can't be reproduced,
pass `SigningSettings(pure = true)` to `Signing`, or override it per bundle with `signing.decision(bundle) { it.copy(pure = true) }`.

The **decision server** refuses to sign an impure decision, unless you set `dangerouslySignImpureDecisions = true`.
Think carefully before you do, because an auditor then **can't find a wrong output**, for example after another service
gave a false response to `http.send`. Turn it on only if the readers of the decisions trust the server and those
services.

## The values of a signed decision

By default, a signed decision only holds the **SHA-256** of the input, the data and the policy. That's enough to check
them, but not to read them. If you want a reader to have the facts without access to the system that made the decision,
you can **include the values** as well:

- `DecisionSigner.sign(..., include = setOf(Inclusion.INPUT, Inclusion.POLICY))` includes the **input** and the **policy
  source**, which is the `.rego` files and the `.manifest` of the bundle. `Inclusion.DATA` includes the **data** that
  the query got.
- The **verifier** computes the SHA-256 of each included value again. If it's not the one in the decision, the
  verification fails.
- A decision with all three values **reproduces itself**: `decision.reproduce(null, rego, null, null)`.

On a **decision server**, the caller asks for values with the query parameter `include`, for example
`?include=input,policy`. You choose what they're allowed to ask for with `Inclusions`, and by default that's nothing. If
they ask for something that you don't allow, they get a 400 with the code `invalid_parameter`.

| Option of `Inclusions` | Flag of `rego4k run --server` | What a request can ask for |
|---|---|---|
| `allowInputInAttestations` | `--allow-input-in-attestations` | the **input**. The caller sent it, so the caller learns nothing new. |
| `dangerouslyAllowPolicyInAttestations` | `--dangerously-allow-policy-in-attestations` | the **policy source** |
| `dangerouslyAllowDataInAttestations` | `--dangerously-allow-data-in-attestations` | the **data** |
| `default` | `--include-in-attestations` | the values of a request with no parameter `include` |

Two of these are called **dangerous** because they show a part of your bundle to more people:

- **`dangerouslyAllowPolicyInAttestations`.** Each caller of the route, and each system that later reads a decision,
  sees the **whole policy**: its rules, its exceptions, and each name, limit or address in the Rego. Some teams keep
  their Rego confidential. Turn it on only if the policy has nothing confidential, for example an open-source policy or
  a demo.
- **`dangerouslyAllowDataInAttestations`.** Each caller of the route, and each system that later reads a decision, sees
  **all of the data**: for example the lists of users, the limits, and the keys or tokens in the data files. A caller
  can ask for a decision only to read the data. Turn it on only if each caller may see all of the data, or if the data
  holds nothing secret.

You can do the same on the command line with `rego4k sign-decision --include input,policy`. The data and the policy
source need the same dangerous flags. When you run `rego4k reproduce-decision`, you don't need `-b` or `-i` for the
values that the decision includes.

## Sign an input

A decision is only as good as its input. If an **upstream** system sends you the input, it can sign it for one
entrypoint. The decision then holds the **signed input**, so the server can prove where it came from.

`InputSigner` signs the input with the **time of its clock** and a **new random id**:

```kotlin docs-signing-input
```

The README of [`rego4k-signing-verifier`](/docs/modules/#rego4k-signing-verifier) has the **format** of signed decisions
and inputs, and shows how to **verify** them with cosign. The README of
[`rego4k-server-signing`](/docs/modules/#rego4k-server-signing) explains how the server names the **principal** and
checks the signed inputs.
