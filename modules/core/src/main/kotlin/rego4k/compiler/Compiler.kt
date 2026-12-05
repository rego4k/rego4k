package rego4k.compiler

import rego4k.ast.Body
import rego4k.ast.Module
import rego4k.compiler.checks.RuleGraph
import rego4k.compiler.checks.safevars.Expansion
import rego4k.compiler.stages.PolicyCompile
import rego4k.compiler.stages.QueryCompile
import rego4k.compiler.typecheck.TypeChecker
import rego4k.optins.Rego4kVolatile
import rego4k.ast.terms.Scalar
import rego4k.values.Str
import rego4k.types.FunctionType
import rego4k.types.Type
import rego4k.types.ScalarType
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Var
import rego4k.ast.terms.refToName
import rego4k.errors.RegoException
import rego4k.compiler.compiled.CompiledPolicy
import rego4k.compiler.compiled.CompiledQuery
import rego4k.parser.body

/**
 * The function that OPA makes of a template string (`internal.template_string`). The checks of OPA examine its calls
 * (see [rego4k.compiler.checks.safevars.Expansion]). The evaluator evaluates a template string itself.
 */
@Rego4kVolatile val TEMPLATE_STRING = Ref(Var("internal"), listOf(Scalar(Str("template_string"))))

/** The types of the functions that a policy can call without a rule: the [builtins], and the call of a template string (see [TEMPLATE_STRING]). */
fun functionTypes(builtins: Map<String, FunctionType>): Map<String, FunctionType> =
    builtins + (refToName(TEMPLATE_STRING) to Type.function(Type.arrayOf(Type.ANY), result = ScalarType.STRING))

/**
 * Compiles parsed modules into a [CompiledPolicy], and queries into a [CompiledQuery]. `Rego` gets it as a part, so that
 * a user can replace it or decorate it. `Compiler(builtins, generative)` gives [RegoCompiler], the compiler of rego4k.
 */
interface Compiler {
    /** Compiles [modules] into a policy. If the modules have errors, it throws a [RegoException] with all the errors of the stage that failed. */
    fun compile(modules: List<Module>): CompiledPolicy

    /** Compiles a query against [policy]. The arities of the functions of [policy] show the output argument of a call. */
    fun compileQuery(body: Body, policy: CompiledPolicy): CompiledQuery

    /**
     * Compiles a query for a partial evaluation against [policy]: as [compileQuery], but without the vars that capture
     * the values of its expressions, as OPA's `rego` package compiles a query for `Partial`.
     */
    fun compilePartialQuery(body: Body, policy: CompiledPolicy): CompiledQuery

    /**
     * True if [body] has no type errors against the types of the rules of [policy], as OPA's `PassesTypeCheck`. The
     * partial evaluator drops a residual query or a support rule whose body fails, because that body is never true.
     */
    fun passesTypeCheck(body: Body, policy: CompiledPolicy): Boolean

    companion object {
        /**
         * The compiler of rego4k, with the type checker of OPA. [builtins] are the types of the builtins, by name.
         * [generative] are the names of the builtins that give any number of results, for example `walk`.
         */
        operator fun invoke(builtins: Map<String, FunctionType>, generative: Set<String>): Compiler =
            RegoCompiler(builtins, generative, TypeChecker(functionTypes(builtins)))
    }
}

/**
 * The compiler of rego4k (see [Compiler]). [builtins] are the types of the builtins, by name. `print` is not a builtin:
 * the evaluator handles it. [generative] are the names of the builtins that give any number of results, for example
 * `walk`. The constructor is volatile, because the [typeChecker] is volatile.
 *
 * A compile is a series of stages in the order of OPA's stages: [PolicyCompile] for the modules of a policy, and
 * [QueryCompile] for a query. Each compile has its own state, so a compiler can compile many policies and queries,
 * also at the same time.
 *
 * Two of them are equal if they give the same results: their builtins have the same signatures
 * ([FunctionType.signature]), their [generative] builtins are the same and their type checkers are equal. The key of a
 * cached policy compares them.
 */
class RegoCompiler @Rego4kVolatile constructor(
    val builtins: Map<String, FunctionType>,
    val generative: Set<String>,
    @property:Rego4kVolatile val typeChecker: TypeChecker,
) : Compiler {
    private val signatures = builtins.mapValues { it.value.signature }

    /** The types of the functions, with the call that OPA makes of a template string (see [functionTypes]). */
    private val types = functionTypes(builtins)

    /** The number of arguments of the builtin [name], or null if it is not a builtin. `print` takes any number. */
    fun builtinArity(name: String): Int? = if (name == "print") -1 else types[name]?.args?.size

    /** The names of the builtins, with `eq` (`=`), `assign` (`:=`) and `print`, which the evaluator handles itself. */
    val builtinNames = builtins.keys + setOf("eq", "assign", "print")

    override fun compile(modules: List<Module>): CompiledPolicy = PolicyCompile(this, modules).compile()

    override fun compileQuery(body: Body, policy: CompiledPolicy): CompiledQuery = QueryCompile(this, body, policy, partial = false).compile()

    override fun compilePartialQuery(body: Body, policy: CompiledPolicy): CompiledQuery = QueryCompile(this, body, policy, partial = true).compile()

    override fun passesTypeCheck(body: Body, policy: CompiledPolicy): Boolean =
        typeChecker.checkQuery(body, policy.ruleTypes, RuleGraph.of(policy.root), emptyMap(), equalsAsUnification = false).isEmpty()

    override fun equals(other: Any?) =
        this === other || other is RegoCompiler && signatures == other.signatures && generative == other.generative && typeChecker == other.typeChecker

    override fun hashCode() = signatures.hashCode()
}
