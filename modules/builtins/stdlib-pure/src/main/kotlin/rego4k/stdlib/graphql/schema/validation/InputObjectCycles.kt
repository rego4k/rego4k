package rego4k.stdlib.graphql.schema.validation

import rego4k.stdlib.go.GoFmt
import rego4k.stdlib.graphql.ast.Definition
import rego4k.stdlib.graphql.ast.FieldDefinition
import rego4k.stdlib.graphql.schema.Schema
import rego4k.optins.Rego4kVolatile

/**
 * gqlparser's `validateInputObjectCircularRefs`: no input object refers to itself through a path of non-null fields.
 * A nullable field or a list ends a path. See https://spec.graphql.org/October2021/#sec-Input-Objects.Circular-References.
 */
@Rego4kVolatile fun validateInputObjectCircularRefs(schema: Schema) {
    // A type on the field path makes a cycle. A visited type is already checked.
    val visited = HashSet<String>()
    val fieldPath = ArrayList<FieldDefinition>()
    val fieldPathIndexByTypeName = HashMap<String, Int>()

    fun detectCycle(def: Definition) {
        if (!visited.add(def.name)) return
        fieldPathIndexByTypeName[def.name] = fieldPath.size
        for (field in def.fields) {
            if (!field.type.nonNull || field.type.namedType == "") continue
            val fieldType = schema.types[field.type.namedType]
            if (fieldType == null || fieldType.kind != "INPUT_OBJECT") continue
            fieldPath += field
            fieldPathIndexByTypeName[fieldType.name]?.let { cycleIndex ->
                val cyclePath = fieldPath.subList(cycleIndex, fieldPath.size)
                schemaError(cyclePath[0].position, "Cannot reference Input Object ${GoFmt.goQuote(fieldType.name)} within itself through " +
                    "a series of non-null fields: ${GoFmt.goQuote(cyclePath.joinToString(".") { it.name })}.")
            }
            detectCycle(fieldType)
            fieldPath.removeAt(fieldPath.size - 1)
        }
        fieldPathIndexByTypeName.remove(def.name)
    }

    for (name in sorted(schema.types.keys)) {
        val def = schema.types.getValue(name)
        if (def.kind == "INPUT_OBJECT") detectCycle(def)
    }
}
