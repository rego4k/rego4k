package rego4k.values

class Str(val value: String) : Value() {
    override val sortOrder = 3
    override val typeName = "string"
    override fun compareSameType(other: Value) = compareCodePoints(value, (other as Str).value)
    override fun equals(other: Any?) = other is Str && other.value == value
    override fun hashCode() = value.hashCode()

    companion object {
        /** Compares strings by Unicode code point. This gives the same order as Go, which compares the UTF-8 bytes. */
        fun compareCodePoints(a: String, b: String): Int {
            var i = 0
            var j = 0
            while (i < a.length && j < b.length) {
                val ca = a.codePointAt(i)
                val cb = b.codePointAt(j)
                if (ca != cb) return ca.compareTo(cb)
                i += Character.charCount(ca)
                j += Character.charCount(cb)
            }
            return (a.length - i).compareTo(b.length - j)
        }
    }
}
