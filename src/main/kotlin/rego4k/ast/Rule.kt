package rego4k.ast

import rego4k.Value

data class Rule(
    val head: Head,
    val body: Body,
    val isDefault: Boolean = false,
    val elseRule: Rule? = null,
    val location: Location? = null,
    /** Normalised `# METADATA` annotations (an object including `scope`), if any. */
    val annotations: Value? = null,
) {
    val kind: RuleKind
        get() = when {
            head.args != null -> RuleKind.FUNCTION
            head.key != null -> RuleKind.MULTI
            else -> RuleKind.SINGLE
        }
}
