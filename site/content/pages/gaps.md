# Gaps

There are a few features of [OPA](https://www.openpolicyagent.org) that rego4k doesn't have. We've left these out on
purpose, so if you depend on one of them, rego4k might not be for you.

## Delta bundles

If a running OPA gets its data from a **bundle server**, and the data changes often, it'd be a waste to download the
whole bundle each time. So OPA can also download a **delta bundle**, which only has the changes to the data.

rego4k is a **library**. It has no bundle service that downloads anything, and no store of activated bundles that a
delta could change. Your application loads a **complete bundle**, and can change the data itself before each evaluation,
so delta bundles wouldn't help you here.

## v0 Rego

rego4k only reads **Rego v1**. If your bundle has `rego_version: 0`, you'll get a `BundleException`.

## Deprecated builtins

OPA marks some of its builtins as **deprecated**, and rego4k doesn't have those: `any`, `all`, `cast_array`,
`cast_boolean`, `cast_null`, `cast_object`, `cast_set`, `cast_string`, `set_diff`, `re_match` and `net.cidr_overlap`.

You can use something else instead. For example:

- `true in xs` for `any(xs)`
- `a - b` for `set_diff`
- `regex.match` for `re_match`
