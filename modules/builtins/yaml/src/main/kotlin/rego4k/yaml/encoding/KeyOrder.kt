package rego4k.yaml.encoding

import rego4k.yaml.golang.GoValue
import rego4k.optins.Rego4kVolatile

/**
 * The order of the keys of a mapping, as go-yaml's `keyList.Less` gives it for strings. It is a natural order:
 * - Two letters have the order of their code points.
 * - A character that is not a letter comes before a letter, but after a digit it comes after a letter.
 * - Numbers of digits have the order of their values: `a9` comes before `a10`.
 */
@Rego4kVolatile fun compareKeys(a: GoValue, b: GoValue): Int {
    val x = (a as GoValue.Str).value.codePoints().toArray()
    val y = (b as GoValue.Str).value.codePoints().toArray()
    return when {
        less(x, y) -> -1
        less(y, x) -> 1
        else -> 0
    }
}

private fun less(a: IntArray, b: IntArray): Boolean {
    var digits = false
    for (i in 0 until minOf(a.size, b.size)) {
        if (a[i] == b[i]) {
            digits = Character.isDigit(a[i])
            continue
        }
        val aLetter = Character.isLetter(a[i])
        val bLetter = Character.isLetter(b[i])
        if (aLetter && bLetter) return a[i] < b[i]
        if (aLetter || bLetter) return if (digits) aLetter else bLetter
        // Neither is a letter: compare the numbers that start here. A zero continues a number before it.
        var aNumber = 0L
        var bNumber = 0L
        if (a[i] == '0'.code || b[i] == '0'.code) {
            var j = i - 1
            while (j >= 0 && Character.isDigit(a[j])) {
                if (a[j] != '0'.code) {
                    aNumber = 1
                    bNumber = 1
                    break
                }
                j--
            }
        }
        var aEnd = i
        while (aEnd < a.size && Character.isDigit(a[aEnd])) aNumber = aNumber * 10 + (a[aEnd++] - '0'.code)
        var bEnd = i
        while (bEnd < b.size && Character.isDigit(b[bEnd])) bNumber = bNumber * 10 + (b[bEnd++] - '0'.code)
        if (aNumber != bNumber) return aNumber < bNumber
        if (aEnd != bEnd) return aEnd < bEnd
        return a[i] < b[i]
    }
    return a.size < b.size
}
