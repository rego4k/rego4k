package rego4k.compiler

import rego4k.values.Str
import rego4k.ast.Import
import rego4k.ast.Module
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Var
import rego4k.compiler.typecheck.errors.text
import rego4k.errors.RegoException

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
            globals[imp.name] = imp.path
        }
    }
    return globals
}

/**
 * OPA's error for each import of a module with the name of an earlier import of the module (`checkDuplicateImports`).
 * For example, `import data.b as a` after `import data.a`.
 */
internal fun duplicateImports(modules: List<Module>): List<RegoException> = modules.flatMap { m ->
    val seen = HashMap<String, Import>()
    m.imports.mapNotNull { imp ->
        seen.putIfAbsent(imp.name, imp)?.let { earlier ->
            val text = "import ${text(earlier.path, emptyMap())}" + (earlier.alias?.let { " as $it" } ?: "")
            RegoException(RegoException.COMPILE, "import must not shadow $text", imp.location)
        }
    }
}
