package rego4k.types

import rego4k.values.Value

/**
 * The type of a Rego value, as OPA's type checker sees it (`v1/types` in OPA). The compiler examines the types of the terms
 * of each expression, and a builtin declares the types of its arguments and its result ([FunctionType]).
 *
 * The scalar types are [ScalarType.NULL], [ScalarType.BOOLEAN], [ScalarType.NUMBER] and [ScalarType.STRING]. The composite types are [ArrayType], [ObjectType] and [SetType].
 * [AnyType] is a union of types, and [ANY] is the union of all types.
 *
 * ```
 * Type.function(Type.arrayOf(ScalarType.NUMBER), result = ScalarType.NUMBER)   // the type of `sum` for arrays: (array[number]) => number
 * Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.STRING)     // the type of `upper`, with the names of OPA
 * Type.anyOf(ScalarType.STRING, ScalarType.NUMBER)                             // any<number, string>
 * ```
 */
sealed interface Type : Comparable<Type> {

    /** The position of this kind of type in OPA's order of types. */
    val order: Int

    override fun compareTo(other: Type): Int = compareTypes(this, other)

    companion object {
        /** The union of all types. */
        val ANY: Type = AnyType(emptyList())

        /** The union of [types]. */
        fun anyOf(vararg types: Type): Type = AnyType.of(types.asList())

        /** An array of any length, with elements of type [of]. */
        fun arrayOf(of: Type): Type = ArrayType(emptyList(), of)

        /** A set with elements of type [of]. */
        fun setOf(of: Type): Type = SetType(of)

        /** An object with keys of type [key] and values of type [value]. */
        fun objectOf(key: Type, value: Type): Type = ObjectType(emptyList(), key to value)

        /** A function with the types of its [args] and of its [result]. */
        fun function(vararg args: Type, result: Type): FunctionType = FunctionType(args.map(::FunctionArg), FunctionArg(result))

        /** A function with the names and the types of its [args] and of its [result]. */
        fun function(vararg args: Pair<String, Type>, result: Pair<String, Type>): FunctionType =
            FunctionType(args.map { (name, type) -> FunctionArg(type, name) }, FunctionArg(result.second, result.first))

        /** A function that takes [arity] arguments of any type and gives a result of any type. */
        fun anyFunction(arity: Int): FunctionType = FunctionType(List(arity) { FunctionArg(ANY) }, FunctionArg(ANY))

        /** The type of the value [v]: a scalar type, or a composite type with the types of the elements. */
        fun of(v: Value): Type = typeOf(v)
    }
}

