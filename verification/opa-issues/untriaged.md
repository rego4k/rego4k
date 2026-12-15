# The untriaged bug reports of OPA

`verification/opa-issues/issues.py` writes this page. Do not change it by hand. See
[the README](README.md) for how to triage an issue.

- **Bug reports:** 1033, of which **14 are not triaged**.
- **Security advisories:** 6, of which **1 are not triaged**.

## Security advisories

- [GHSA-3286-9922-cjp3](https://github.com/open-policy-agent/opa/security/advisories/GHSA-3286-9922-cjp3) In-place mutation of interned empty set leaks across policies (critical, 2026-12-09)

## Bug reports

- [#9790](https://github.com/open-policy-agent/opa/issues/9790) PE copy-propagation can move unintended refs into the scope of a `with` target (open; partial-eval)
- [#9783](https://github.com/open-policy-agent/opa/issues/9783) wasm: `regex.match` aborts or hangs after more than 100 distinct patterns, because the regex cache frees a pattern that is still in use (closed)
- [#9771](https://github.com/open-policy-agent/opa/issues/9771) Partial evaluation (-O 1 / -O 2) miscompiles `every` + `with`: `plugBody` omits `expr.With`, causing `rego_unsafe_var_error` (open)
- [#9761](https://github.com/open-policy-agent/opa/issues/9761) Queries can return undefined or wrong results while a delta bundle is being activated (closed)
- [#9758](https://github.com/open-policy-agent/opa/issues/9758) opa fmt generates invalid Rego escapes for control characters (open)
- [#9749](https://github.com/open-policy-agent/opa/issues/9749) net.cidr_merge panics on merged IPv6 ranges in ::/8, such as ::1/128 listed twice (closed)
- [#9747](https://github.com/open-policy-agent/opa/issues/9747) io.jwt.decode panics on a token with a non-string cty header (closed)
- [#9746](https://github.com/open-policy-agent/opa/issues/9746) io.jwt.decode_verify is undefined for malformed tokens; deny-style JWT checks are skipped (open)
- [#9728](https://github.com/open-policy-agent/opa/issues/9728) `opa fmt` changes policy semantics by removing parentheses in arithmetic expressions (closed)
- [#9724](https://github.com/open-policy-agent/opa/issues/9724) test: Using refs in test names has all tests fail (open; usability)
- [#9720](https://github.com/open-policy-agent/opa/issues/9720) Compile API: an untranslatable reference not raised as fragment error (closed)
- [#9710](https://github.com/open-policy-agent/opa/issues/9710) fmt: template strings can lose backslashes when formatting escaped braces (closed)
- [#9706](https://github.com/open-policy-agent/opa/issues/9706) ast: `import rego.v2` relatively expensive (closed; performance)
- [#9693](https://github.com/open-policy-agent/opa/issues/9693) bundle: delta bundle upsert with empty/root patch path panics in applyPatches (slice bounds out of range \[:-1\]) (open)
