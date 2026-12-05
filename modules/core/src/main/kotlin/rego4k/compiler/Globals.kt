package rego4k.compiler

import rego4k.values.Str
import rego4k.ast.Import
import rego4k.ast.Module
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Call
import rego4k.ast.traversals.compareTerms
import rego4k.ast.traversals.exprs
import rego4k.ast.terms.ArrayTerm
import rego4k.ast.terms.ObjectTerm
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.compiler.typecheck.errors.text
import rego4k.errors.RegoException
import rego4k.optins.Rego4kVolatile

// The global names of a module: the rules of its package, and its imports. Each name stands for a ref.

/** For each package, the names of the rules in it. For example the rule `allow` in `package authz` is `data.authz.allow`. */
@Rego4kVolatile fun packageGlobals(modules: List<Module>): Map<List<String>, Map<String, Ref>> =
    modules.groupBy { packagePath(it.pkg) }.mapValues { (pkg, mods) ->
        mods.flatMap { it.rules }.map { (it.head.ref.head as Var).name }.toSet().associateWith { name ->
            Ref(Var("data"), (pkg + name).map { Scalar(Str(it)) })
        }
    }

/** The global names of [module]: the rules of its package ([packageGlobals]), then its imports of `data` and `input`. */
@Rego4kVolatile fun moduleGlobals(module: Module, packageGlobals: Map<String, Ref>): Map<String, Ref> {
    val globals = HashMap(packageGlobals)
    for (imp in module.imports) {
        val head = (imp.path.head as Var).name
        if (head == "data" || head == "input") {
            globals[imp.name] = imp.path
        }
    }
    return globals
}

/**
 * OPA's error for each import of a module with the name of an earlier import of the module (`checkDuplicateImports`).
 * For example, `import data.b as a` after `import data.a`.
 */
@Rego4kVolatile fun duplicateImports(modules: List<Module>): List<RegoException> = modules.flatMap { m ->
    val seen = HashMap<String, Import>()
    m.imports.mapNotNull { imp ->
        seen.putIfAbsent(imp.name, imp)?.let { earlier ->
            val text = "import ${text(earlier.path, emptyMap())}" + (earlier.alias?.let { " as $it" } ?: "")
            RegoException(RegoException.COMPILE, "import must not shadow $text", imp.location)
        }
    }
}

/**
 * OPA's error for each function with an arg that is `input` or `data` (`resolveRefsInRule`). As in OPA, the check looks
 * in the items of arrays and in the values of objects, not in sets and in the keys of objects.
 */
@Rego4kVolatile fun rootShadows(modules: List<Module>): List<RegoException> = modules.flatMap { m ->
    m.rules.mapNotNull { rule ->
        rule.head.args?.firstNotNullOfOrNull(::shadowedRoot)
            ?.let { RegoException(RegoException.COMPILE, "args must not shadow $it (use a different variable name)", rule.location) }
    }
}

/**
 * OPA's errors for each rule and each assigned var with the name `input` or `data` (`checkRootDocumentOverrides`). For
 * example, `input := 1`, as a rule or in a body at any depth.
 */
@Rego4kVolatile fun rootOverrides(modules: List<Module>): List<RegoException> = modules.flatMap { m -> m.rules }.flatMap { rule ->
    val ruleError = shadowedRoot(rule.head.ref.head)?.let { RegoException(RegoException.COMPILE, "rules must not shadow $it (use a different rule name)", rule.location) }
    listOfNotNull(ruleError) + rule.exprs().mapNotNull { e ->
        ((e.kind as? TermExpr)?.term as? Call)?.takeIf { it.opName == "assign" }?.args?.firstOrNull()?.takeIf { it is Var || it is Ref }?.let(::shadowedRoot)
            ?.let { RegoException(RegoException.COMPILE, "variables must not shadow $it (use a different variable name)", e.location) }
    }
}

/** The name of the document `input` or `data` that [t] is or holds, or null. */
private fun shadowedRoot(t: Term): String? = when (t) {
    is Var -> t.name.takeIf { it == "input" || it == "data" }
    is Ref -> if (t.path.isEmpty()) shadowedRoot(t.head) else null
    is ArrayTerm -> t.items.firstNotNullOfOrNull(::shadowedRoot)
    is ObjectTerm -> t.entries.firstNotNullOfOrNull { shadowedRoot(it.second) }
    else -> null
}

/**
 * The entries of an object literal, where the keys that are the same name are one key, as in OPA. For example, the keys
 * `r` and `data.p.r` are one key in `package p`. [name] gives the term of a var or a ref key after the resolution of the
 * global names. OPA resolves the keys in the order of the terms, so the entry with the last key in that order stays.
 * It stays at the place of the first entry with the key.
 */
@Rego4kVolatile inline fun uniqueKeys(entries: List<Pair<Term, Term>>, name: (Term) -> Term): List<Pair<Term, Term>> {
    val kept = LinkedHashMap<Term, Pair<Term, Term>>()
    for (entry in entries) {
        val key = entry.first.let { if (it is Var || it is Ref) name(it) else it }
        kept[key] = kept[key]?.takeIf { compareTerms(entry.first, it.first) < 0 } ?: entry
    }
    return kept.values.toList()
}
