package rego4k.stdlib.graphql.schema

import rego4k.stdlib.graphql.ast.Definition
import rego4k.stdlib.graphql.ast.DirectiveDefinition
import rego4k.stdlib.graphql.ast.Position
import rego4k.stdlib.graphql.ast.SchemaDocument
import rego4k.stdlib.graphql.ast.Type
import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.errors.GraphQLException

private fun schemaError(msg: String, position: Position? = null): Nothing = throw GraphQLException(GraphQLError(msg, position))

private val inputKinds = setOf("SCALAR", "ENUM", "INPUT_OBJECT")
private val outputKinds = setOf("SCALAR", "OBJECT", "INTERFACE", "UNION", "ENUM")

/**
 * Makes a [Schema] from the prelude and a schema document, as gqlparser's `ValidateSchemaDocument`.
 * It has only the checks of the schema that the conformance suite tests. It throws a [GraphQLException] at the first error.
 */
internal fun loadSchema(doc: SchemaDocument): Schema {
    val types = LinkedHashMap<String, Definition>()
    val directives = LinkedHashMap<String, DirectiveDefinition>()
    for (d in prelude.definitions) types[d.name] = Definition(d.kind, d.description, d.name, d.directives, d.interfaces, d.fields, d.types, d.enumValues, true)
    for (d in prelude.directives) directives[d.name] = d
    for (d in doc.definitions) {
        if (types[d.name]?.builtIn == false) schemaError("Cannot redeclare type ${d.name}.", d.position)
        types[d.name] = d
    }
    for (d in doc.directives) {
        if (d.name in directives && prelude.directives.none { it.name == d.name }) schemaError("Cannot redeclare directive ${d.name}.")
        directives[d.name] = d
    }
    for (e in doc.extensions) {
        val cur = types[e.name]
        types[e.name] = if (cur == null) e else {
            if (cur.kind != e.kind) schemaError("Cannot extend type ${e.name} because the base type is a ${cur.kind}, not ${e.kind}.", e.position)
            Definition(cur.kind, cur.description, cur.name, cur.directives + e.directives, cur.interfaces + e.interfaces, cur.fields + e.fields,
                cur.types + e.types, cur.enumValues + e.enumValues, cur.builtIn, cur.position)
        }
    }
    val roots = HashMap<String, String>()
    val schemaDefs = doc.schema + doc.schemaExtension
    if (doc.schema.size > 1) schemaError("Cannot have multiple schema entry points, consider schema extensions instead.")
    for (sd in schemaDefs) for (ot in sd.operationTypes) {
        val t = types[ot.type] ?: schemaError("Schema root ${ot.operation} refers to a type ${ot.type} that does not exist.")
        if (t.kind != "OBJECT") schemaError("Schema root ${ot.operation} refers to a type ${ot.type} that is not an object.")
        roots[ot.operation] = ot.type
    }
    if (schemaDefs.isEmpty()) {
        for ((operation, type) in listOf("query" to "Query", "mutation" to "Mutation", "subscription" to "Subscription")) {
            if (types[type]?.kind == "OBJECT") roots[operation] = type
        }
    }

    fun checkType(t: Type, allowed: Set<String>, what: String, position: Position?) {
        val d = types[t.name] ?: schemaError("Undefined type ${t.name}.", position)
        if (d.kind !in allowed) schemaError("$what must be ${if (allowed === inputKinds) "an input" else "an output"} type, not ${d.kind}.", position)
    }
    for (d in types.values) {
        if (d.builtIn) continue
        if (d.name.startsWith("__")) schemaError("Name \"${d.name}\" must not begin with \"__\", which is reserved by GraphQL introspection.", d.position)
        when (d.kind) {
            "OBJECT", "INTERFACE" -> {
                if (d.fields.isEmpty()) schemaError("${d.kind} ${d.name}: must define one or more fields.", d.position)
                val seen = HashSet<String>()
                for (f in d.fields) {
                    if (!seen.add(f.name)) schemaError("Field ${d.name}.${f.name} can only be defined once.", f.position)
                    checkType(f.type, outputKinds, "${d.name}.${f.name}", f.position)
                    for (a in f.arguments) checkType(a.type, inputKinds, "${d.name}.${f.name}(${a.name})", a.position)
                }
                for (name in d.interfaces) {
                    val iface = types[name] ?: schemaError("Undefined type \"$name\".", d.position)
                    if (iface.kind != "INTERFACE") schemaError("${d.kind} ${d.name} must only implement interfaces, not ${iface.kind} $name.", d.position)
                    for (f in iface.fields) {
                        val impl = d.field(f.name) ?: schemaError("For ${d.name} to implement $name it must have a field called ${f.name}.", d.position)
                        if (!isSubType(types, impl.type, f.type)) schemaError("For ${d.name} to implement $name the field ${f.name} must have type ${f.type}.", d.position)
                    }
                    for (transitive in iface.interfaces) if (transitive !in d.interfaces)
                        schemaError("${d.kind} ${d.name} must implement $transitive because it is implemented by $name.", d.position)
                }
            }
            "INPUT_OBJECT" -> {
                if (d.fields.isEmpty()) schemaError("INPUT_OBJECT ${d.name}: must define one or more input fields.", d.position)
                for (f in d.fields) checkType(f.type, inputKinds, "${d.name}.${f.name}", f.position)
            }
            "UNION" -> {
                if (d.types.isEmpty()) schemaError("UNION ${d.name}: must define one or more unique member types.", d.position)
                for (m in d.types) {
                    val t = types[m] ?: schemaError("Undefined type \"$m\".", d.position)
                    if (t.kind != "OBJECT") schemaError("UNION type \"$m\" must be OBJECT.", d.position)
                }
            }
            "ENUM" -> {
                if (d.enumValues.isEmpty()) schemaError("ENUM ${d.name}: must define one or more unique enum values.", d.position)
                val seen = HashSet<String>()
                for (v in d.enumValues) if (!seen.add(v.name)) schemaError("Enum value ${d.name}.${v.name} can only be defined once.", d.position)
            }
        }
    }
    for (d in doc.directives) for (a in d.arguments) checkType(a.type, inputKinds, "@${d.name}(${a.name})", a.position)

    // As gqlparser does, add the introspection fields to the query type after the checks.
    roots["query"]?.let { name ->
        val q = types.getValue(name)
        types[name] = Definition(q.kind, q.description, q.name, q.directives, q.interfaces, q.fields + queryIntrospectionFields, q.types,
            q.enumValues, q.builtIn, q.position)
    }
    return Schema(types, directives, roots["query"]?.let(types::getValue), roots["mutation"]?.let(types::getValue), roots["subscription"]?.let(types::getValue))
}

private fun isSubType(types: Map<String, Definition>, sub: Type, sup: Type): Boolean {
    if (sup.nonNull && !sub.nonNull) return false
    if (sub.nonNull && !sup.nonNull) return isSubType(types, sub.withNonNull(false), sup)
    if ((sub.elem != null) != (sup.elem != null)) return false
    if (sub.elem != null) return isSubType(types, sub.elem, sup.elem!!)
    if (sub.namedType == sup.namedType) return true
    val supDef = types[sup.namedType] ?: return false
    val subDef = types[sub.namedType] ?: return false
    return (supDef.kind == "INTERFACE" && sup.namedType in subDef.interfaces) || (supDef.kind == "UNION" && sub.namedType in supDef.types)
}
