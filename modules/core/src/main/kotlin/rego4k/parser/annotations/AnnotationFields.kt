package rego4k.parser.annotations

import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/**
 * The fields of a `# METADATA` block that OPA reads into a type: `authors`, `related_resources` and `schemas`.
 * Each function gives the value as OPA reports it, or throws a [FieldException] with OPA's message.
 */
@Rego4kVolatile object AnnotationFields {
    class FieldException(message: String) : Exception(message)

    /** The annotations [a] with each author and each related resource as OPA reports it. */
    fun read(a: Obj): Obj {
        var out = a
        (a["related_resources"] as? Arr)?.let { out = out.with(Str("related_resources"), Arr(it.items.map(::relatedResource))) }
        (a["schemas"] as? Arr)?.items?.forEach(::checkSchema)
        (a["authors"] as? Arr)?.let { out = out.with(Str("authors"), Arr(it.items.map(::author))) }
        return out
    }

    /**
     * An author: `"name <email>"` or an object with `name` and `email`. As in OPA, the last word of a string is the email
     * if it is in `<` and `>`.
     */
    private fun author(v: Value): Obj = when (v) {
        is Str -> {
            val words = v.value.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) fail("author", v, "author is an empty string")
            val last = words.last()
            val hasEmail = last.length >= 2 && last.startsWith("<") && last.endsWith(">")
            val name = (if (hasEmail) words.dropLast(1) else words).joinToString(" ")
            authorObject(name, if (hasEmail) last.substring(1, last.length - 1) else "")
        }
        is Obj -> {
            val name = stringField(v, "name").trim()
            val email = stringField(v, "email").trim()
            if (name.isEmpty() && email.isEmpty()) fail("author", v, "'name' and/or 'email' values required in object")
            authorObject(name, email)
        }
        else -> fail("author", v, "invalid value type, must be string or map")
    }

    /** As in OPA's JSON, an empty name or email is not in the object. */
    private fun authorObject(name: String, email: String) =
        Obj(listOfNotNull(email.takeIf { it.isNotEmpty() }?.let { Str("email") to Str(it) }, name.takeIf { it.isNotEmpty() }?.let { Str("name") to Str(it) }))

    /** A related resource: a URL, or an object with `ref` and an optional `description`. */
    private fun relatedResource(v: Value): Obj = when (v) {
        is Str -> if (v.value.isEmpty()) fail("related-resource", v, "ref URL may not be empty string") else Obj.of("ref" to v)
        is Obj -> {
            val ref = stringField(v, "ref").trim()
            if (ref.isEmpty()) fail("related-resource", v, "'ref' value required in object")
            val description = stringField(v, "description").trim()
            Obj(listOfNotNull(description.takeIf { it.isNotEmpty() }?.let { Str("description") to Str(it) }, Str("ref") to Str(ref)))
        }
        else -> fail("related-resource", v, "invalid value type, must be string or map")
    }

    /** A schema: an object with one path, and a schema ref (a string) or a schema definition (an object). */
    private fun checkSchema(v: Value) {
        val (path, schema) = (v as? Obj)?.entries?.firstOrNull() ?: return
        if (schema !is Str && schema !is Obj) throw FieldException("invalid schema declaration for path \"${(path as? Str)?.value ?: goString(path)}\"")
    }

    private fun stringField(o: Obj, key: String) = (o[key] as? Str)?.value ?: ""

    private fun fail(kind: String, v: Value, reason: String): Nothing = throw FieldException("invalid $kind definition ${goString(v)}: $reason")

    /** The value as Go's `fmt` writes it with `%s`. For example, the number 1 is `%!s(int=1)`. */
    private fun goString(v: Value): String = when (v) {
        is Str -> v.value
        is Bool -> "%!s(bool=${v.value})"
        is Num -> if (v.text.any { it in ".eE" }) "%!s(float64=${v.text})" else "%!s(int=${v.text})"
        is Null -> "%!s(<nil>)"
        is Arr -> v.items.joinToString(" ", "[", "]") { goString(it) }
        is Obj -> v.entries.sortedBy { (k, _) -> (k as? Str)?.value ?: "" }.joinToString(" ", "map[", "]") { (k, x) -> "${goString(k)}:${goString(x)}" }
        else -> v.toString()
    }
}
