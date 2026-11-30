package rego4k.compiler.compiled

import rego4k.ast.Body
import rego4k.parser.body

/** A query after compilation: its body, resolved and reordered for safety, and the vars that the results show. */
class CompiledQuery(val body: Body, val resultVars: List<String>)
