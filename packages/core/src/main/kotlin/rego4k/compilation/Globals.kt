package rego4k.compilation

import rego4k.values.Str
import rego4k.ast.Module
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Var

// The global names of a module: the rules of its package, and its imports. Each name stands for a ref.

/** For each package, the names of the rules in it. For example the rule `allow` in `package authz` is `data.authz.allow`. */
internal fun packageGlobals(modules: List<Module>): Map<List<String>, Map<String, Ref>> =
    modules.groupBy { packagePath(it.pkg) }.mapValues { (pkg, mods) ->
        mods.flatMap { it.rules }.map { (it.head.ref.head as Var).name }.toSet().associateWith { name ->
            Ref(Var("data"), (pkg + name).map { Scalar(Str(it)) })
        }
    }

/** The global names of [module]: the rules of its package ([packageGlobals]), then its imports of `data` and `input`. */
internal fun moduleGlobals(module: Module, packageGlobals: Map<String, Ref>): Map<String, Ref> {
    val globals = HashMap(packageGlobals)
    for (imp in module.imports) {
        val head = (imp.path.head as Var).name
        if (head == "data" || head == "input") {
            // `import data.a.b` is `b`, and `import input` is `input`, unless `as` gives a name
            val alias = imp.alias ?: (imp.path.path.lastOrNull() as? Scalar)?.value?.let { (it as Str).value } ?: head
            globals[alias] = imp.path
        }
    }
    return globals
}
