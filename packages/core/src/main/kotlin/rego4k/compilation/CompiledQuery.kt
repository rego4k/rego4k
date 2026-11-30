package rego4k.compilation

import rego4k.ast.Body

/** A query after compilation: its body, resolved and reordered for safety, and the vars that the results show. */
class CompiledQuery(val body: Body, val resultVars: List<String>)
