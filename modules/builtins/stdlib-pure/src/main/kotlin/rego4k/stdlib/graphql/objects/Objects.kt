package rego4k.stdlib.graphql.objects

import rego4k.stdlib.graphql.ast.Argument
import rego4k.stdlib.graphql.ast.ChildValue
import rego4k.stdlib.graphql.ast.Directive
import rego4k.stdlib.graphql.ast.FieldDefinition
import rego4k.stdlib.graphql.ast.ValueKind
import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.errors.GraphQLException
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Null
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import rego4k.stdlib.graphql.ast.Type as AstType
import rego4k.stdlib.graphql.ast.Value as AstValue
import rego4k.optins.Rego4kVolatile

// The AST objects of OPA: the JSON of the gqlparser AST, without the positions, the null values and the empty arrays and objects.
// The parts that query documents and schema documents share.

/** An object without the null values and the empty arrays and objects, as OPA's `pruneIrrelevantGraphQLASTNodes`. */
@Rego4kVolatile fun obj(vararg kv: Pair<String, Value?>): Obj = Obj(kv.mapNotNull { (k, v) ->
    if (v == null || v is Null || v is Arr && v.size == 0 || v is Obj && v.isEmpty()) null else Str(k) to v
})

@Rego4kVolatile fun <T> arr(xs: List<T>, f: (T) -> Value): Value? = if (xs.isEmpty()) null else Arr(xs.map(f))

@Rego4kVolatile fun AstType.toObject(): Value = obj("NamedType" to Str(namedType), "Elem" to elem?.toObject(), "NonNull" to Bool(nonNull))

@Rego4kVolatile fun AstValue.toObject(): Value = obj(
    "Raw" to Str(raw), "Children" to arr(children) { c -> obj("Name" to Str(c.name), "Value" to c.value.toObject()) },
    "Kind" to Num(kind.ordinal), "ExpectedTypeHasDefault" to Bool(expectedTypeHasDefault),
)

@Rego4kVolatile fun directives(d: List<Directive>) = arr(d) { obj("Name" to Str(it.name), "Arguments" to arguments(it.arguments), "Location" to Str("")) }

@Rego4kVolatile fun arguments(a: List<Argument>) = arr(a) { obj("Name" to Str(it.name), "Value" to it.value.toObject()) }

@Rego4kVolatile fun fieldDefinitions(f: List<FieldDefinition>): Value? = arr(f) {
    obj("Description" to Str(it.description), "Name" to Str(it.name), "Arguments" to fieldDefinitions(it.arguments),
        "DefaultValue" to it.defaultValue?.toObject(), "Type" to it.type.toObject(), "Directives" to directives(it.directives))
}

// The other direction: an AST object as an argument of a builtin. A missing key gives the zero value of Go.

@Rego4kVolatile fun Value?.str(k: String) = (get(k) as? Str)?.value ?: ""
@Rego4kVolatile fun Value?.bool(k: String) = (get(k) as? Bool)?.value ?: false
@Rego4kVolatile fun Value?.list(k: String): List<Value> = (get(k) as? Arr)?.items ?: emptyList()
@Rego4kVolatile fun Value?.get(k: String): Value? = (this as? Obj)?.get(k)
@Rego4kVolatile fun Value.strings(k: String): List<String> = list(k).map { (it as Str).value }

@Rego4kVolatile fun Value?.toType(): AstType = AstType(str("NamedType"), get("Elem")?.toType(), bool("NonNull"))

@Rego4kVolatile fun Value?.toAstValue(): AstValue {
    val n = (get("Kind") as? Num)?.toIntOrNull() ?: 0
    val kind = ValueKind.entries.getOrNull(n) ?: throw GraphQLException(GraphQLError("unknown value kind $n"))
    return AstValue(str("Raw"), list("Children").map { ChildValue(it.str("Name"), it.get("Value").toAstValue()) }, kind,
        expectedTypeHasDefault = bool("ExpectedTypeHasDefault"))
}

@Rego4kVolatile fun Value.toDirectives(k: String) = list(k).map { Directive(it.str("Name"), it.toArguments()) }

@Rego4kVolatile fun Value.toArguments() = list("Arguments").map { Argument(it.str("Name"), it.get("Value").toAstValue()) }

@Rego4kVolatile fun Value.toFieldDefinitions(k: String): List<FieldDefinition> = list(k).map {
    FieldDefinition(it.str("Description"), it.str("Name"), it.toFieldDefinitions("Arguments"), it.get("DefaultValue")?.toAstValue(),
        it.get("Type").toType(), it.toDirectives("Directives"))
}
