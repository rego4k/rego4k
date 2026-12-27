# The untriaged bug reports of OPA

`verification/opa-issues/issues.py` writes this page. Do not change it by hand. See
[the README](README.md) for how to triage an issue.

- **Bug reports:** 1040, of which **21 are not triaged**.
- **Security advisories:** 13, of which **8 are not triaged**.

## Security advisories

- [GHSA-3286-9922-cjp3](https://github.com/open-policy-agent/opa/security/advisories/GHSA-3286-9922-cjp3) In-place mutation of interned empty set leaks across policies (critical, 2026-12-09)
- [GHSA-5g9p-48c5-fv9h](https://github.com/open-policy-agent/opa/security/advisories/GHSA-5g9p-48c5-fv9h) glob.match: rule indexer mismatch can skip rule bodies (medium, 2026-12-16)
- [GHSA-7f3v-xhx9-r8wj](https://github.com/open-policy-agent/opa/security/advisories/GHSA-7f3v-xhx9-r8wj) Compiled Wasm policy with `json.is_valid` can cause Wasm VM heap-corruption (high, 2026-12-16)
- [GHSA-3vxw-p2w9-mgrj](https://github.com/open-policy-agent/opa/security/advisories/GHSA-3vxw-p2w9-mgrj) Object lookups can miss keys when an object comprehension repeats a key (medium, 2026-12-16)
- [GHSA-j899-53v3-qr3r](https://github.com/open-policy-agent/opa/security/advisories/GHSA-j899-53v3-qr3r) object.subset: repeated array elements can stand in for missing set elements (medium, 2026-12-16)
- [GHSA-23v7-jj5x-3vqm](https://github.com/open-policy-agent/opa/security/advisories/GHSA-23v7-jj5x-3vqm) Optimized bundles with several entrypoints could evaluate the wrong negation (high, 2026-12-16)
- [GHSA-vr2q-gvqr-8546](https://github.com/open-policy-agent/opa/security/advisories/GHSA-vr2q-gvqr-8546) OPA Policy API allows takeover of the authorization policy through `system` packages (high, 2026-12-16)
- [GHSA-9fg8-2894-vcxm](https://github.com/open-policy-agent/opa/security/advisories/GHSA-9fg8-2894-vcxm) Partial evaluation and optimized builds drop authored defined-checks of variables when only used in negation (high, 2026-12-16)

## Bug reports

- [#9855](https://github.com/open-policy-agent/opa/issues/9855) Rule index skips a matching glob.match rule when the delimiter is non-ASCII (open)
- [#9852](https://github.com/open-policy-agent/opa/issues/9852) opa fmt replaces the rule head when a second body has a comment in it (open)
- [#9839](https://github.com/open-policy-agent/opa/issues/9839) compile: -O=2 inlining drops runtime eval_conflict_error for conflicting complete and partial-object rules (open)
- [#9837](https://github.com/open-policy-agent/opa/issues/9837) Regression in OPA 1.24.0-dev: negated calls fail on missing fields (open)
- [#9830](https://github.com/open-policy-agent/opa/issues/9830) Regression in v1.23.0: zero-argument call with with silently fails (closed)
- [#9827](https://github.com/open-policy-agent/opa/issues/9827) Bug: Leakage of FD. (open)
- [#9807](https://github.com/open-policy-agent/opa/issues/9807) Type checker skips expressions in `not` blocks with `future.keywords.not` (open)
- [#9790](https://github.com/open-policy-agent/opa/issues/9790) PE copy-propagation can move unintended refs into the scope of a `with` target (open; partial-eval)
- [#9783](https://github.com/open-policy-agent/opa/issues/9783) wasm: `regex.match` aborts or hangs after more than 100 distinct patterns, because the regex cache frees a pattern that is still in use (closed)
- [#9771](https://github.com/open-policy-agent/opa/issues/9771) Partial evaluation (-O 1 / -O 2) miscompiles `every` + `with`: `plugBody` omits `expr.With`, causing `rego_unsafe_var_error` (open)
- [#9761](https://github.com/open-policy-agent/opa/issues/9761) Queries can return undefined or wrong results while a delta bundle is being activated (closed)
- [#9758](https://github.com/open-policy-agent/opa/issues/9758) opa fmt generates invalid Rego escapes for control characters (closed)
- [#9749](https://github.com/open-policy-agent/opa/issues/9749) net.cidr_merge panics on merged IPv6 ranges in ::/8, such as ::1/128 listed twice (closed)
- [#9747](https://github.com/open-policy-agent/opa/issues/9747) io.jwt.decode panics on a token with a non-string cty header (closed)
- [#9746](https://github.com/open-policy-agent/opa/issues/9746) io.jwt.decode_verify is undefined for malformed tokens; deny-style JWT checks are skipped (open)
- [#9728](https://github.com/open-policy-agent/opa/issues/9728) `opa fmt` changes policy semantics by removing parentheses in arithmetic expressions (closed)
- [#9724](https://github.com/open-policy-agent/opa/issues/9724) test: Using refs in test names has all tests fail (closed; usability)
- [#9720](https://github.com/open-policy-agent/opa/issues/9720) Compile API: an untranslatable reference not raised as fragment error (closed)
- [#9710](https://github.com/open-policy-agent/opa/issues/9710) fmt: template strings can lose backslashes when formatting escaped braces (closed)
- [#9706](https://github.com/open-policy-agent/opa/issues/9706) ast: `import rego.v2` relatively expensive (closed; performance)
- [#9693](https://github.com/open-policy-agent/opa/issues/9693) bundle: delta bundle upsert with empty/root patch path panics in applyPatches (slice bounds out of range \[:-1\]) (closed)
