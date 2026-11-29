package rego4k.ast

import rego4k.Value

data class Module(
    val pkg: Ref,
    val imports: List<Import>,
    val rules: List<Rule>,
    val file: String,
    /** Annotations attached to the package declaration. */
    val annotations: Value? = null,
)
