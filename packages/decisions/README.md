# Signed decisions

A signed decision proves which policy gave which output for which input, when, and for which caller. Two systems take
part, and each one has its own module:

| Module | Artifact | For |
|---|---|---|
| [`verification`](verification/README.md) | `rego4k-decisions-verification` | A system that receives signed decisions. It verifies the certificate chain and the signature, and reads the decision. It has no engine, bundles or builtins. |
| [`signing`](signing/README.md) | `rego4k-decisions-signing` | A system that decides. It evaluates a query of a bundle, signs the decision, and can evaluate the query again to reproduce a decision. |

The signing module uses the verification module for the format: the `Decision`, the in-toto Statement and the DSSE
envelope. The verification module does not use the signing module. [`rego4k-server-policies`](../server/policies/README.md) is a server
that signs decisions with the signing module.
