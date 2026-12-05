# rego4k-cli-decision-signing

`rego4k-cli-decision-signing` is the command line of signed decisions: it signs, verifies and reproduces a decision, and
signs an input. `decisionSigningCommands(rego)` gives four
commands, and [`rego4k-cli-full`](../full/README.md) puts them in the command `rego4k`. The commands use
[`rego4k-signing-signer`](../../signing/signer/README.md) and [`rego4k-signing-verifier`](../../signing/verifier/README.md).
A team can sign, verify and reproduce a decision from a script or a CI step.

## The commands

| Command | What it does |
|---|---|
| `sign-decision <entrypoint>` | Evaluates the entrypoint of the bundle of `-b` with the input of `-i`, and prints the signed decision, a DSSE envelope. `--query <query>` gives a Rego query in place of the entrypoint. `--signed-input-file` adds the signed input of an upstream. `--include <items>` adds values (see [The values of a decision](#the-values-of-a-decision)). |
| `verify-decision <envelope>` | Verifies the signed decision in the file, and prints the decision and its chain as JSON. With an upstream trust, it also verifies the signed input in the decision. |
| `reproduce-decision <envelope>` | Verifies the signed decision, and evaluates its query again with the bundle of `-b` and the input of `-i`. It prints `reproduced: <entrypoint> gives <output>`. It needs no flag for a value that the decision includes. |
| `sign-input <entrypoint>` | Signs the input of `-i` for the entrypoint, as an upstream system does, and prints the signed input, a DSSE envelope. |

The names have the form `<verb>-<object>`. `opa sign` signs a bundle, so `sign-decision` and `sign-input` say what
they sign, and they cannot be confused with OPA's command. One word for each command keeps the `Cli` of
`rego4k-cli-core` simple: it has no subcommands.

Each command can write its output to a file with `-o`. If a file cannot be read, or a bundle, a key, an input or a
signature is not valid, the command prints `error: <reason>` and gives the exit code 1. An error of the command line
prints `Error: <message>` and the usage, with the exit code 1, as for the other commands of `rego4k`.

## The flags of keys and trusts

The flags of a signing key and of a trust are the same in each command, and in the server command of
[`rego4k-cli-server`](../server/README.md). `SigningKeyFlags` and `TrustFlags` of the package `keys` read them.

A signing key has these flags:
- `--signing-key <PEM file>`: the private key, or the secret of an `HS*` algorithm.
- `--signing-algorithm <algorithm>`: the algorithm, for example `ES256`. There is no default, because a wrong
  algorithm gives a signature that nobody can verify.
- `--signing-chain <PEM file>`: the certificate chain of the key, with the certificate of the key first. It is
  optional. Each signature holds it, so that a verifier needs only the certificate of its authority.
- `--signing-key-id <key id>`: the key ID in each signature. The default is `rego4k`.

A trust has a prefix: `--trusted-` for the signer of a decision, and `--upstream-` for the systems that sign inputs:
- `--<prefix>-key <key id>=<PEM file>`: a trusted public key, by its key ID. The flag can occur more than one time.
- `--<prefix>-authority <PEM file>`: the certificates of trusted authorities. The flag can occur more than one time.
- `--<prefix>-algorithm <algorithm>`: the algorithm of the keys or of the certificates.

A trust has keys or authorities. It cannot have both, because `Trust` has one of the two forms.

## The values of a decision

By default, a decision has only the SHA-256 of the input, the data and the policy. `sign-decision --include <items>`
also includes their values, with a comma between the items: `input`, `data` and `policy`. `InclusionFlags` of the
package `inclusions` reads the flags. The server command uses them too.

- `input`: the input. It needs no other flag.
- `policy`: the `.rego` files and the `.manifest` of the bundle. It needs `--dangerously-allow-policy-in-attestations`.
  **The danger:** each reader of the decision sees the whole policy: its rules, its exceptions, and each name, limit
  or address in the Rego. Use it only if the policy has nothing confidential.
- `data`: the data of the bundle. It needs `--dangerously-allow-data-in-attestations`. **The danger:** each reader of
  the decision sees all of the data, for example the lists of users, the limits, and the keys or tokens in the data
  files. Use it only if each reader may see all of the data, or if the data holds nothing secret.

`reproduce-decision` uses the included values. A decision with the input needs no `-i`. A decision with the policy
source and the data needs no `-b`. Thus a decision with all three values reproduces itself:

```sh
rego4k sign-decision -b bundle/ -i input.json --signing-key leaf.key --signing-algorithm ES256 -o decision.json \
  --include input,data,policy --dangerously-allow-data-in-attestations --dangerously-allow-policy-in-attestations authz/allow
rego4k reproduce-decision --trusted-key rego4k=leaf.pem --trusted-algorithm ES256 decision.json
```

If the decision does not include an item, the command needs its flag, for example
`the decision does not include the input: give it with -i`.

## An example

```sh
rego4k sign-input --signing-key billing.key --signing-algorithm ES256 --signing-key-id billing -i input.json -o signed-input.json authz/allow
rego4k sign-decision -b bundle.tar.gz -i input.json --signing-key leaf.key --signing-algorithm ES256 --signing-chain chain.pem \
  --signed-input-file signed-input.json --upstream-key billing=billing.pub --upstream-algorithm ES256 -o decision.json authz/allow
rego4k verify-decision --trusted-authority root.pem --trusted-algorithm ES256 --upstream-key billing=billing.pub --upstream-algorithm ES256 decision.json
rego4k reproduce-decision --trusted-authority root.pem --trusted-algorithm ES256 -b bundle.tar.gz -i input.json decision.json
```

`verify-decision` prints the predicate of the decision and the chain of its signers, the first signer first:

```json
{
  "chain": [
    {"certificates": [], "entrypoint": "authz/allow", "id": "6f1c...", "keyid": "billing", "signed": "input", "timestamp": "2026-12-01T10:00:00Z"},
    {"certificates": ["CN=leaf", "CN=intermediate"], "keyid": "rego4k", "signed": "decision", "timestamp": "2026-12-01T10:00:01Z"}
  ],
  "decision": {"entrypoint": "authz/allow", "output": true, "policy": {"sha256": "84e8..."}, ...}
}
```

If the decision holds a signed input and the command has no upstream trust, the chain has only the decision. A
warning then goes to the errors.

## Decisions of this command line

- The bundle of `-b` is one bundle: a directory or a `.tar.gz` file, read with `Bundle.read`. The hash of the bundle
  is the policy of a decision. Thus the names of the files must be the names in the bundle, as the decision server
  reads them, and not the paths of the command line. The data of a decision is the data of the bundle.
- A decision names no principal. The command line authenticates nobody.
- `sign-decision` does not sign a decision whose query called an impure builtin, unless it records the calls with
  `--dangerously-allow-calls-in-attestations` and the decision includes them with `--include calls`. Nobody can
  reproduce such a decision without the record.
- `sign-decision` checks the signature of a signed input, its input and its entrypoint. It does not check its time or
  its id, because a command line has no window and no store of ids. The decision server checks them.

## Tests

`DecisionSigningCommandsTest` signs an input, signs a decision that holds it, verifies the whole chain, and
reproduces the decision. It also signs decisions with values, reproduces a decision with all its values without `-b`
and `-i`, and checks the dangerous flags. It also gives a query, another authority, a changed envelope, another input, an impure
query, a signed input for another entrypoint, a missing file and the errors of the command line. The keys and the
certificates are the ones of the tests of `rego4k-signing-verifier`.

## Dependencies

- [`rego4k-cli-core`](../core/README.md) (`api`): `Command` and `Flags`.
- [`rego4k-signing-signer`](../../signing/signer/README.md) (`api`): the signer, the verifier and the bundles.
- For the tests only: OPA's builtins.
