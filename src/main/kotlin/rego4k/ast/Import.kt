package rego4k.ast

import rego4k.ast.term.*

data class Import(val path: Ref, val alias: String?)
