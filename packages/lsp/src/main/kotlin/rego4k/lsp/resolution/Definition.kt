package rego4k.lsp.resolution

import org.eclipse.lsp4j.Range
import rego4k.ast.RuleKind
import rego4k.lsp.workspaces.SourceFile

/** A declaration of a data [path] in a [file]: a rule or a package. [nameRange] is the range of the last name of the path. */
sealed interface Definition {
    val file: SourceFile
    val path: List<String>
    val nameRange: Range

    /**
     * A rule, with its `else` branches and its more bodies (`p if { a } { b }`). The parser makes a rule for each more
     * body, but the span of the first rule holds all the bodies. Thus the first rule is the one definition.
     */
    class Rule(override val file: SourceFile, val rule: rego4k.ast.Rule, override val path: List<String>, override val nameRange: Range) : Definition {
        /** The kind of the rule as text, for example `rule`, `default rule`, `multi-value rule` or `function`. */
        val kindName: String get() {
            val kind = when (rule.kind) {
                RuleKind.SINGLE -> "rule"
                RuleKind.MULTI -> "multi-value rule"
                RuleKind.FUNCTION -> "function"
            }
            return if (rule is rego4k.ast.Rule.Default) "default $kind" else kind
        }
    }

    /** A `package` declaration. */
    class Package(override val file: SourceFile, override val path: List<String>, override val nameRange: Range) : Definition
}
