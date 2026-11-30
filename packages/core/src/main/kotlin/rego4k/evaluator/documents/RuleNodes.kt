package rego4k.evaluator.documents

import rego4k.ast.RuleKind
import rego4k.compiler.compiled.RuleNode

/** True if the node has rules that give a value to the data document: all rules that are not functions. */
internal val RuleNode.hasValueRules get() = rules.any { it.kind != RuleKind.FUNCTION }

/** True if the node has function rules. A function is not a part of the data document. */
internal val RuleNode.hasFunctions get() = rules.any { it.kind == RuleKind.FUNCTION }
