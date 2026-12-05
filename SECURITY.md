# Security policy

## Supported versions

The latest release on Maven Central gets the security fixes. Before the version `1.0.0`, an older release gets none.

## Report a vulnerability

Do not open a public issue for a vulnerability. Report it in private on GitHub:

1. Open [Report a vulnerability](https://github.com/rego4k/rego4k/security/advisories/new). You need a GitHub account.
2. Describe the problem: the version, the module, what an attacker can do, and a policy and an input that show it.
   If OPA gives a different result, add its version and its result.
3. Click "Submit report". Only you and the maintainers can read the report.

## What happens next

- A maintainer answers within 7 days, and says if the report is a vulnerability.
- We make the fix in private and release it. We aim to do this within 90 days.
- Then we publish a GitHub security advisory, with a CVE if the problem needs one. It names you, unless you do not
  want that.

## What is a vulnerability

A policy engine decides who can do what. Thus these problems are vulnerabilities:

- **A wrong decision.** rego4k allows what OPA denies for the same policy, data and input. A difference that
  [Divergences from OPA](https://rego4k.dev/divergences/) describes is not a vulnerability.
- **A bypass of a limit.** An evaluation uses much more time or memory than its `Budget` allows. Or a policy calls the
  network or another impure builtin in an engine that has only pure builtins.
- **A signature that must not verify.** rego4k accepts a forged or changed JWT, certificate, bundle or signed decision.
- **Access to the server.** A request gets past the authentication filter of a `DecisionServer`, or the page of the
  debugger runs a script from a policy or an input.
- **An attack through an input.** An input, a policy or a bundle that a program only reads can run code, or write a file
  outside its directory.

These problems are not vulnerabilities. Open a normal issue for them:

- A denial that OPA does not give, if it has no effect on security.
- A policy that runs for a long time without a `Budget`. The evaluator has no limit by default.
- A vulnerable dependency that rego4k does not use in a way that an attacker can reach.
