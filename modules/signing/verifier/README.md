# rego4k-signing-verifier

`rego4k-signing-verifier` verifies signed decisions for a system that receives them. It verifies the signature of a signed
decision and gives the `Decision`: the output, the query, the timestamp, the hash of the policy, the digests of the
input and the data, the principal that sent the input, and the values that the decision includes. It does not evaluate Rego. [`rego4k-signing-signer`](../signer/README.md) signs decisions.

## Contents

- `DecisionVerifier` checks the signature of a signed decision, and gives the `Decision`.
- `Trust` is what a verifier trusts: `Trust.Authorities` (the certificates of authorities) or `Trust.Keys` (keys by key ID).
  `Trust.Signer` is the key ID and the certificate chain of a signature that a trust verified.
- `Decision` holds the facts of a decision. `Principal` is the security principal of the system that sent the input.
  `Query.Entrypoint` (the value of a rule, for example `authz/allow`) and
  `Query.Text` (a Rego query) are the queries.
- `inputs/`: `SignedInput`, an input that an upstream system signed, and `InputClaim`, what the upstream says about
  it. See [A signed input](#a-signed-input).
- `bundles/`: `BundleName`, the name of a bundle in a server that hosts more than one bundle.
- `inclusions/`: `IncludedValues`, the values of the input, the data and the policy source that a decision can
  include, `Inclusion`, the names of these items, and `PolicySource`, the `.rego` files and the `.manifest` of a bundle.
  See [Values in a signed decision](#values-in-a-signed-decision).
- `Key` is a key that signs or verifies decisions. `Sha256` is a digest.
- `envelopes/`: the DSSE envelope. `statements/`: the in-toto Statement. `certificates/`: `CertificateChain`, the
  certificate chain of a key and its check. `errors/`: `DecisionException`.
- `encodings/`: `ProvidedJson`, the JSON form of the provided values that a query read. A signed decision and a
  response of [`rego4k-server-policies`](../../server/policies/README.md) with `provided=true` use the same form.

```kotlin
val verifier = DecisionVerifier(Trust.Authorities(File("authority.pem").readText(), SignatureAlgorithm.ES256))
val decision = verifier.verify(envelope)          // the chain and the signature
if (decision.output == Bool.TRUE) accept()
```

The same in Java:

```java
DecisionVerifier verifier = new DecisionVerifier(new Trust.Authorities(Files.readString(Path.of("authority.pem")), SignatureAlgorithm.ES256));
Decision decision = verifier.verify(envelope);    // throws a DecisionException if the decision does not verify
```

To evaluate the query again, use `Decision.reproduce` of `rego4k-signing-signer`. It needs the bundle, the input and
the data, or the values that the decision includes.

## A signed decision

A signed decision is a [DSSE envelope](https://github.com/secure-systems-lab/dsse) that holds an
[in-toto Statement v1](https://github.com/in-toto/attestation/blob/main/spec/v1/statement.md). The subject of the
statement is the input. The predicate is the decision:

```json
{
  "_type": "https://in-toto.io/Statement/v1",
  "subject": [{"name": "input", "digest": {"sha256": "5e8f..."}}],
  "predicateType": "https://rego4k.dev/decision/v3",
  "predicate": {
    "entrypoint": "authz/allow",
    "output": true,
    "timestamp": "2026-12-01T10:00:00.123456789Z",
    "provided": {"time": "2026-12-01T10:00:00.123456789Z", "zoneData": "2026e"},
    "policy": {"sha256": "9a1c...", "bundle": "billing", "source": {"sha256": "c3f0..."}},
    "data": {"sha256": "4413..."},
    "principal": {"issuer": "https://login.example.com", "subject": "billing"},
    "rego4kVersion": "0.1.0-SNAPSHOT",
    "calledImpureBuiltin": false
  }
}
```

- `entrypoint` or `query`: the query. The output of an entrypoint is the value of the rule. An undefined value has no
  key `output`. The output of a query is an array with the bindings of each solution, as in the result of `opa eval`.
- `timestamp`: the time of the query, from the `InstantSource` of the `Rego`. The verifier checks the certificate
  chain at this time.
- `provided`: the provided values that the query read, with a key for each value: `time` (the time of the query, for
  example for `time.now_ns`), `zoneData` (the version of the time zone data of the JVM), `localZone` (the zone of
  `"Local"`) and `runtime` (the value of `opa.runtime`). A query that read none has an empty object.
  `Decision.provided` gives them, and `decision.reproduce` of `rego4k-signing-signer` gives them to the query again.
  See [The signature covers the provided values](#the-signature-covers-the-provided-values).
- `policy`: `sha256`, the `Bundle.hash` with the revision of the manifest (`RevisionHashTreatment.INCLUDED`), and
  `bundle`, the name of the bundle, if the signer names one (`Decision.bundle`). A server that hosts more than one
  bundle names it. `Bundle.hash` covers all the files of the bundle, also the data files and the examples.
  `source` has the `sha256` of the source of the policy: the canonical JSON form of an object with the path of each
  `.rego` file and of the `.manifest` as a key, and the text of the file as its value (`PolicySource`).
- `input` (the subject) and `data`: the SHA-256 of the canonical JSON form that bundle signing hashes for a structured
  file (`CanonicalJson`). Thus a change to the whitespace or the key order of a JSON document does not change the digest.
- `principal`: the security principal of the system that sent the input, if the signer names one. See
  [The principal](#the-principal).
- `rego4kVersion`: the version of rego4k. A fix in rego4k can change an output.
- `calledImpureBuiltin`: true if the query called an impure builtin (see
  [A builtin is pure, provided or impure](https://rego4k.dev/builtins/#a-builtin-is-pure-provided-or-impure)). Only a decision with the
  record of its calls (`calls`, see `CallsJson`) can be reproduced.
- `signedInput`: the DSSE envelope of the input as an upstream system signed it, if the request had one. This field is
  optional. See [The chain of authority](#the-chain-of-authority).

A decision can also include values. Then it has `input` with `value`, `value` in `data`, and `files` in the `source`
of `policy`. See [Values in a signed decision](#values-in-a-signed-decision).

## Values in a signed decision

By default, a decision holds only the SHA-256 of the input, of the data and of the policy. The signer can also
include the value of each of these items (`DecisionSigner.sign(..., include = setOf(Inclusion.INPUT, Inclusion.POLICY))`).
Then a reader has the facts of the decision without access to the system that made it:

```json
"input": {"value": {"user": "alice"}},
"policy": {"sha256": "9a1c...", "bundle": "billing",
           "source": {"sha256": "c3f0...", "files": {".manifest": "{\"revision\": \"r1\"}", "authz/policy.rego": "package authz\n..."}}},
"data": {"sha256": "4413...", "value": {"admins": ["alice"]}}
```

- `input.value`: the input. The subject keeps the SHA-256 of the input, so cosign verifies the decision as before.
- `data.value`: the data that the query got, the whole data document. The data can hold secrets. Thus a decision server
  includes it only with the option `dangerouslyAllowDataInAttestations` (see
  [`rego4k-server-signing`](../../server/signing/README.md)).
- `policy.source.files`: the `.rego` files and the `.manifest` of the bundle, by path. It does not hold the data
  files, the wasm modules or the examples. Some teams keep their Rego confidential. Thus a decision server includes it
  only with the option `dangerouslyAllowPolicyInAttestations`.

`Decision.of` computes the SHA-256 of each included value again: the canonical JSON form of the input and of the
data, and of the object of the files. If a SHA-256 is not the SHA-256 in the decision, the verification fails, for
example with `the SHA-256 of the included input is not the digest of the subject input`. Thus a decision with values
stays verifiable. `Bundle.hash` covers the data files too, so a verifier cannot compute it from the source alone. The
SHA-256 of the source is the digest that the files prove. The signer states that the source is from the bundle with
the hash in `policy.sha256`. To check this, compare `policy.source.sha256` with `Bundle.policySource().sha256` of the bundle.

`Decision.included` gives the values. `Decision.reproduce` uses an included value if the caller does not give the item.
A decision that includes the input, the data and the policy source reproduces itself:
`decision.reproduce(null, rego, null, null)`.

## The signature covers the provided values

The signer sets the provided values, so the caller does not know them before the query. Thus the decision must prove
them, as it proves the output. `provided` is in the predicate, and the predicate is in the payload. The DSSE signature
covers all the bytes of the payload and its type (the PAE). Thus a changed `time`, `zoneData`, `localZone` or
`runtime`, and a removed or an added key, make the verification fail. `DecisionTest` in `rego4k-signing-signer`
changes and removes each key, and the verification fails each time.

We do not add a digest of the provided values to the subject or to the predicate. We decided this for these reasons:
- A digest adds a proof only for a verifier that checks the digest without the payload. No verifier does this. A
  verifier must read the payload to get the provided values, and the signature already covers the payload.
- The subject is the artifact that the decision is about: the input. cosign compares the digest of a subject with a
  file that the caller has. The caller has no file of the provided values. It gets them from the decision.
- `policy` and `data` are digests by default because the bundle and the data are large, and can be secret. The
  provided values are small, and a verifier needs their values, not a digest, to reproduce the decision.

## The version of the predicate

The predicate type ends with the version of the format: `https://rego4k.dev/decision/v3`. A change that a verifier of
the old version cannot read, for example a new required field, gets a new version. A verifier rejects a statement of
another version, with the message `the predicate type is not https://rego4k.dev/decision/v<n>`.

An optional field can come without a new version, as the name of the bundle in `policy` and `signedInput` did. A verifier that does not
know it ignores it. The signature covers it, as it covers all the statement.

Version 2 added the required `source` of `policy`, and the values of the input, the data and the policy source. A
verifier of version 1 would read a decision with values, but it would not check the values against their SHA-256.
Version 1 is removed.

Version 3 added the reads of a lazy input, and the subject `reads` (see "The reads of a lazy input"). A verifier of
version 2 would look for the subject `input`. The meaning of the digest of the subject changed, so the format has a new
version. Version 2 is removed: the signer writes only version 3, and the verifier reads only version 3.

## The reads of a lazy input

`DecisionSigner.sign` with a `Source` evaluates the query with a lazy input (see `Prepared.recorded` in
[`rego4k-core`](../../core/README.md)). The query reads only the parts of the input that it needs, and the decision holds
these reads in `reads` (`SignedRead`): the root, the path, the aspect, and the SHA-256 of the canonical JSON of what the
read gave. An `absent` read has no SHA-256. With `Inclusion.INPUT`, each read holds its value too.

The subject of the decision has the name `reads`, and its digest is the SHA-256 of the canonical JSON of `reads`
without the values. `Decision.of` checks the digest, and the SHA-256 of each value. `Decision.reproduce` builds the
parts of the input from the values of the reads, or takes the whole input from the caller. The query must read the
same parts again, with the same digests.

## The principal

A decision can name the security principal of the system that sent the input: `{"issuer": ..., "subject": ...}`. The
signer gets it from the authentication of the request. The signer does not authenticate the caller itself. Thus a
verifier trusts the signer for the principal, as it trusts the signer for the output.

The principal is an issuer and a subject, not one string. A subject has a meaning only for the issuer that
authenticated it. Two identity providers can each have a user `alice`, and a verifier must not take one for the other.
Each common form of authentication has the two parts:
- a JWT or an OIDC token: the claims `iss` and `sub`;
- a TLS client certificate: the issuer and the subject of the certificate;
- SPIFFE: the trust domain and the SPIFFE ID.

A verifier compares both parts, for example `decision.principal == Principal("https://login.example.com", "billing")`.
A changed principal changes the signed bytes, so the signature does not verify.

## The trust of a verifier

A verifier trusts the certificates of authorities, or keys by key ID.

**`Trust.Authorities`**: the PEM certificates of one or more authorities, roots or intermediates, and the algorithm of
the signatures. The verifier needs only the certificate of the authority, not the key of each signer. Each signature
of the envelope holds the certificate chain of its key in the field `x5c`. The verifier does these steps:
1. It examines the leaf certificate (the first of the chain). Its key usage, if it has one, must have
   `digitalSignature`. Its extended key usage, if it has one, must have `codeSigning`, as cosign requires. Thus a
   certificate of a TLS server cannot sign a decision.
2. The JDK builds a certification path (PKIX, RFC 5280) from the leaf to a trusted authority, with the certificates of
   the chain. The time of validity is the timestamp of the decision: each certificate of the path must be valid at
   that time. Each authority in the path must be a CA that can sign certificates. The verifier does not examine
   revocation.
3. The public key of the leaf, with the algorithm, verifies the signature.

The timestamp is a fact that the signer signs. Thus a verifier trusts the signer for the time. A leaf that expired
still verifies a decision with an earlier timestamp. A key that leaked can sign a decision with an earlier timestamp.
To prove the time, a third party must record it, for example a timestamp authority or the Rekor log of Sigstore.
rego4k does not do this.

An `HS*` algorithm cannot be the algorithm of an authority, because a certificate holds a public key, not a secret.

**`Trust.Keys`**: the keys by key ID. The envelope names the key with its `keyid`. The verifier finds the key by this
ID. The key can be a PEM public key, a certificate or a private key, or the secret of an `HS*` algorithm. The verifier
does not examine a certificate chain.

## The certificate chain in the envelope

DSSE has no field for a certificate, and the in-toto Statement is about the subject, not about the signer. We compared
these places for the chain:
- **A field of the signature.** The JWS header `x5c` (RFC 7515) holds the chain of the key that signed: the DER form of
  each certificate in standard base64, the certificate of the key first. A DSSE signature with the same field `x5c`
  keeps the chain next to the signature that it is for. DSSE tools ignore a field that they do not know.
- **A Sigstore bundle.** It holds the DSSE envelope and the certificate (`verificationMaterial`). It is a different
  file format, and cosign v2 reads it only with `--new-bundle-format`. It also expects a Sigstore log entry or a
  timestamp.
- **The statement.** The chain would then be part of the signed bytes. The chain does not need a signature: a verifier
  checks it against the authority.

We chose the field `x5c` of the signature. The envelope stays a plain DSSE envelope, with the same name and the same
form as in a JWS. cosign v2.5.3 ignores the field. It verifies a signed decision with the certificate and the chain
in files (`CosignTest` in `rego4k-signing-signer`):

```sh
cosign verify-blob-attestation --certificate leaf.pem --certificate-chain intermediate-and-root.pem \
  --certificate-identity https://decisions.example.com --certificate-oidc-issuer-regexp '.*' \
  --insecure-ignore-sct=true --insecure-ignore-tlog=true \
  --signature decision.json --type https://rego4k.dev/decision/v3 input.json
```

cosign needs a chain that ends with the root. `Trust.Authorities` can also trust an intermediate.

cosign does not read the predicate. It checks the signature, the predicate type and the digest of the subject. Thus
it verifies a decision with values in the same way (`CosignTest`). It does not check the included values against
their SHA-256. `rego4k-signing-verifier` does.

## Why DSSE and in-toto, not a JWS

We compared three formats:
- **A JWS**, as OPA's bundle signatures use. A JWS has the algorithm in its header (`alg`), and a verifier must not
  trust it. The JWS header can name the key (`kid`), hold the certificate chain (`x5c`) or the thumbprint (`x5t#S256`).
  No tool knows what a JWS of a decision means.
- **A DSSE envelope.** It signs the bytes of the payload and their type (the PAE), with no base64 and no header to
  parse first. It has no algorithm field, so the key of the verifier decides the algorithm. The envelope names the key
  with `keyid`. Sigstore (cosign, the Rekor log) and the in-toto tools read DSSE.
- **An in-toto Statement in a DSSE envelope.** This is the format of software attestations, for example SLSA provenance.
  The statement binds the predicate to the digest of a subject. cosign and the in-toto tools verify it with a key.

We chose the in-toto Statement in a DSSE envelope. A team can verify and store decisions with the tools that it uses
for its other attestations. The format is as simple as a JWS. It uses the same keys and the same 13 algorithms as bundle
signing (`rego4k-signing-utils`). One difference: an ECDSA signature has the DER form of DSSE tools, not the JWS form.
cosign v2 verifies a signed decision with a key (`CosignTest` in `rego4k-signing-signer`, with `COSIGN_BIN`):

```sh
cosign verify-blob-attestation --key public_key.pem --signature decision.json \
  --type https://rego4k.dev/decision/v3 --insecure-ignore-tlog=true input.json
```

`input.json` must hold the canonical JSON form of the input, because cosign compares its SHA-256 with the subject.

## A signed input

An upstream system can sign the input that it sends to a decision server, with its own key. A signed input is a DSSE
envelope with an in-toto Statement, as a signed decision is. The subject is the input. The predicate has the type
`https://rego4k.dev/input/v1`:

```json
{
  "_type": "https://in-toto.io/Statement/v1",
  "subject": [{"name": "input", "digest": {"sha256": "a5cd97f8496e61268797de605913bd8a29ac3af68ec6af1bea67fdb50c2c0ebf"}}],
  "predicateType": "https://rego4k.dev/input/v1",
  "predicate": {"entrypoint": "authz/allow", "timestamp": "2026-12-01T10:00:00Z", "id": "0f6c9d4e-5a1b-4f7e-9c2d-3b8a6e1f4d07"}
}
```

- The subject is the SHA-256 of the canonical JSON form of the input (`CanonicalJson`), as in a signed decision. The
  statement has exactly one subject. A verifier ignores its name.
- `entrypoint`: the path of the decision that the input is for, with no `/` first, for example `authz/allow`.
- `timestamp`: the time of the signature, in RFC 3339 form. A verifier checks the certificate chain at this time.
- `id`: a value that the upstream chooses for this input only. Use a random UUID.

`SignedInput.verify(envelope, upstreams)` checks the signature with the `Trust` of the upstreams, and gives the
`InputClaim` and the `Trust.Signer`: the key ID and the certificate chain of the signature. It does not examine the
time, the entrypoint or the id. The receiver decides what it accepts. `SignedInput.checkFor(input, query)` checks that
the signed input is for the digest of an input and for an entrypoint.

A reader also accepts the `_type` `https://in-toto.io/Statement/v0.1`, because `cosign attest-blob` of cosign v2 writes it.
Version 1 has the same fields.

## Make a signed input in another language

An upstream on the JVM uses `InputSigner` of [`rego4k-signing-signer`](../signer/README.md#sign-an-input). An upstream in
another language does these steps:
1. Write the input in canonical JSON: the keys of each object in order, no whitespace, no HTML escapes, and each number
   as in the input. Send these bytes, or the same value, as the input.
2. Calculate the SHA-256 of these bytes, as 64 lowercase hex digits.
3. Make the statement with the digest, the entrypoint, the time and a new UUID, in canonical JSON. This is the payload.
4. Make the PAE of DSSE: `DSSEv1`, a space, the number of bytes of the payload type, a space, the payload type, a space,
   the number of bytes of the payload, a space, and the payload.
5. Sign the PAE with the key of the upstream. ECDSA gives the DER form, as in cosign. See `SignatureAlgorithm`.
6. Write the envelope: the payload in standard base64, and each signature with its `keyid` and its `sig` in standard base64.
   For `Trust.Authorities`, add the certificate chain in `x5c` (see
   [The certificate chain in the envelope](#the-certificate-chain-in-the-envelope)).

This shell script does the steps with openssl, for an ES256 key in `billing.key` and the canonical input in `input.json`:

```sh
entrypoint=authz/allow
id=$(uuidgen | tr 'A-Z' 'a-z')
timestamp=$(date -u +%Y-%m-%dT%H:%M:%SZ)
type=application/vnd.in-toto+json
digest=$(openssl dgst -sha256 -r input.json | cut -d' ' -f1)
printf '{"_type":"https://in-toto.io/Statement/v1","predicate":{"entrypoint":"%s","id":"%s","timestamp":"%s"},"predicateType":"https://rego4k.dev/input/v1","subject":[{"digest":{"sha256":"%s"},"name":"input"}]}' \
  "$entrypoint" "$id" "$timestamp" "$digest" > statement.json
printf 'DSSEv1 %d %s %d ' ${#type} "$type" "$(wc -c < statement.json)" | cat - statement.json > pae.bin
sig=$(openssl dgst -sha256 -sign billing.key pae.bin | openssl base64 -A)
printf '{"payloadType":"%s","payload":"%s","signatures":[{"keyid":"billing-2026","sig":"%s"}]}' \
  "$type" "$(openssl base64 -A < statement.json)" "$sig" > signed-input.json
```

A worked example. The input `{"user":"alice"}` (16 bytes, with no newline) has the SHA-256
`a5cd97f8496e61268797de605913bd8a29ac3af68ec6af1bea67fdb50c2c0ebf`. With the id
`0f6c9d4e-5a1b-4f7e-9c2d-3b8a6e1f4d07` and the time `2026-12-01T10:00:00Z`, the payload has 325 bytes:

```json
{"_type":"https://in-toto.io/Statement/v1","predicate":{"entrypoint":"authz/allow","id":"0f6c9d4e-5a1b-4f7e-9c2d-3b8a6e1f4d07","timestamp":"2026-12-01T10:00:00Z"},"predicateType":"https://rego4k.dev/input/v1","subject":[{"digest":{"sha256":"a5cd97f8496e61268797de605913bd8a29ac3af68ec6af1bea67fdb50c2c0ebf"},"name":"input"}]}
```

The PAE starts with `DSSEv1 28 application/vnd.in-toto+json 325 {"_type":...`. The envelope has this form. An ECDSA
signature is different each time:

```json
{"payloadType":"application/vnd.in-toto+json","payload":"eyJfdHlwZSI6Imh0dHBzOi8vaW4tdG90by5pby9TdGF0ZW1lbnQvdjEiLCJwcmVkaWNhdGUiOnsi...","signatures":[{"keyid":"billing-2026","sig":"MEUCIQCtVAaEGP1z..."}]}
```

`SignedInputTest` checks that `InputClaim` writes these exact bytes. cosign v2 verifies the envelope of the script:

```sh
cosign verify-blob-attestation --key billing.pub --signature signed-input.json \
  --type https://rego4k.dev/input/v1 --insecure-ignore-tlog=true input.json
```

**With cosign.** `cosign attest-blob` of cosign v2 makes a compatible envelope. cosign reads only its own key format,
so import the PEM key first. cosign writes an empty `keyid`. The key ID is not in the signed bytes, so `jq` can set it
after the signature:

```sh
printf '{"entrypoint":"authz/allow","id":"%s","timestamp":"%s"}' "$(uuidgen | tr 'A-Z' 'a-z')" "$(date -u +%Y-%m-%dT%H:%M:%SZ)" > predicate.json
cosign import-key-pair --key billing.pem --output-key-prefix billing
cosign attest-blob --key billing.key --predicate predicate.json --type https://rego4k.dev/input/v1 \
  --tlog-upload=false --yes --output-signature cosign.json input.json
jq -c '.signatures[0].keyid = "billing-2026"' cosign.json > signed-input.json
```

cosign writes a statement of version 0.1, and gives the subject the name of the file. A verifier accepts both.
`CosignTest` in `rego4k-signing-signer` runs `import-key-pair` and `attest-blob` if `COSIGN_BIN` names a cosign v2 binary.
It sets the key ID in Kotlin, not with `jq`.

## The chain of authority

A signed decision with a signed input proves two facts, and the facts are for the same input:
1. The upstream system signed this input for this entrypoint, at its timestamp. The signature of the signed input proves it.
2. The decision server evaluated this policy (by the hash of its bundle) on this input, and got this output. The
   signature of the decision proves it.

The decision holds the whole envelope of the signed input in `signedInput`. Its subject digest is the subject digest of the
decision, and its `entrypoint` is the `entrypoint` of the decision. Thus one verifier can check the chain with no call
to the server or to the upstream. It needs the trust of the server and the trust of the upstreams:

```kotlin
val verifier = DecisionVerifier(
    Trust.Authorities(File("decisions-root.pem").readText(), SignatureAlgorithm.ES256),
    upstreams = Trust.Keys(mapOf("billing-2026" to Key(File("billing.pub").readText(), SignatureAlgorithm.ES256))),
)
val decision = verifier.verify(envelope)
val input = decision.signedInput ?: reject()   // the server did not get a signed input
input.signer.keyId                              // billing-2026: the upstream that signed the input
decision.principal                              // the caller, as the server's authentication found it
```

The verifier checks the signature of the decision, then the signature of the signed input at its own timestamp, then
the digest and the entrypoint. If one check fails, `verify` throws a `DecisionException`. A verifier with no
`upstreams` ignores `signedInput`, as a verifier of an older version does. Then `decision.signedInput` is null.

The verifier does not check the time or the id of the signed input. The server did that when it got the request. A
verifier can compare `input.claim.timestamp` with `decision.timestamp` itself.

The principal and the signer of the input can be different systems. The principal is the system that sent the
request, for example a gateway. The signer is the system that made the input. A decision names both.

## Why it is a separate module

A system that receives decisions only verifies them. It does not need the engine of the policy, bundles or a server.
This module has no bundles and no builtins. The signer and `Decision.reproduce` are in `rego4k-signing-signer`,
because they evaluate Rego.

## Dependencies

- [`rego4k-signing-utils`](../utils/README.md) (`api`), for the keys, the algorithms and the canonical JSON. It uses the
  values and the JSON text of [`rego4k-core`](../../core/README.md).
- No third-party libraries. The module uses the cryptography of the JDK.
