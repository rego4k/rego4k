package rego4k

/**
 * The name of a Rego module file, for example `authz/policy.rego`. Each [rego4k.ast.Location] in the module holds it,
 * so error messages show it: `authz/policy.rego:3: rego_parse_error: ...`.
 */
@JvmInline
value class RegoFileName(val value: String) {
    override fun toString() = value
}
