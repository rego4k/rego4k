package rego4k.ast

data class Var(val name: String) : Term {
    val isWildcard get() = name.startsWith("\$_") || name == "_"
    val isGenerated get() = name.startsWith("$")
}
