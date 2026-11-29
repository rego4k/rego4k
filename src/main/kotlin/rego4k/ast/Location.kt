package rego4k.ast

data class Location(val file: String, val row: Int, val col: Int) {
    override fun toString() = "$file:$row"
}
