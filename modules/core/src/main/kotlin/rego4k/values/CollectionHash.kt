package rego4k.values

import rego4k.optins.Rego4kVolatile

/**
 * The hash of a collection when it is made, or [DEFERRED] if the collection has a lazy element (see [Value.deferred]).
 * The elements have their hashes already, so the hash of a collection needs no recursion. Each [value] is the hash of the
 * Java collection. The high 32 bits of [bits] are 0, or they mark a deferred hash.
 */
@Rego4kVolatile @JvmInline value class CollectionHash private constructor(private val bits: Long) {
    val isDeferred: Boolean get() = bits < 0
    val value: Int get() = bits.toInt()

    /** Returns false if the hashes show that the collections are not equal. A deferred hash shows nothing. */
    fun canEqual(other: CollectionHash): Boolean = bits == other.bits || isDeferred || other.isDeferred

    companion object {
        val DEFERRED = CollectionHash(Long.MIN_VALUE)

        private fun of(hash: Int) = CollectionHash(hash.toLong() and 0xFFFFFFFFL)

        fun ofList(items: List<Value>): CollectionHash {
            var hash = 1
            for (item in items) {
                if (item.deferred) return DEFERRED
                hash = 31 * hash + item.hashCode()
            }
            return of(hash)
        }

        fun ofSet(items: Set<Value>): CollectionHash {
            var hash = 0
            for (item in items) {
                if (item.deferred) return DEFERRED
                hash += item.hashCode()
            }
            return of(hash)
        }

        fun ofMap(map: Map<Value, Value>): CollectionHash {
            var hash = 0
            for ((key, value) in map) {
                if (key.deferred || value.deferred) return DEFERRED
                hash += key.hashCode() xor value.hashCode()
            }
            return of(hash)
        }
    }
}
