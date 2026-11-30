package rego4k.stdlib.regex

/*
 * The functions of Go's `regexp` package that OPA uses, on any [CompiledRegex]. They copy Go's rules for empty
 * matches. Go counts in UTF-8 bytes and steps over one rune after an empty match. These functions count in UTF-16
 * indices and step over one code point, so they do not divide a surrogate pair.
 */

/** Go's `FindAllStringSubmatchIndex(input, n)`. If [n] is negative, it finds all matches. */
internal fun CompiledRegex.findAll(input: String, n: Long): List<IntArray> {
    val matches = ArrayList<IntArray>()
    var pos = 0
    var prevMatchEnd = -1
    while ((n < 0 || matches.size < n) && pos <= input.length) {
        val match = find(input, pos) ?: break
        // Go does not accept an empty match right after the previous match.
        val accept = !(match[1] == pos && match[0] == prevMatchEnd)
        pos = if (match[1] > pos) match[1] else nextCodePoint(input, pos)
        prevMatchEnd = match[1]
        if (accept) matches += match
    }
    return matches
}

/**
 * Go's `Split(input, -1)`: the texts between the matches. If [pattern] is not empty and [input] is empty, the
 * result is one empty text.
 */
internal fun CompiledRegex.split(pattern: String, input: String): List<String> {
    if (pattern.isNotEmpty() && input.isEmpty()) return listOf("")
    val texts = ArrayList<String>()
    var beg = 0
    var end = 0
    for (match in findAll(input, -1)) {
        end = match[0]
        if (match[1] != 0) texts += input.substring(beg, end)
        beg = match[1]
    }
    if (end != input.length) texts += input.substring(beg)
    return texts
}

/** Go's `ReplaceAllString(input, template)`. It expands `$1` and `${name}` in [template] for each match. */
internal fun CompiledRegex.replaceAll(input: String, template: String): String {
    val out = StringBuilder()
    var lastMatchEnd = 0
    var searchPos = 0
    while (searchPos <= input.length) {
        val match = find(input, searchPos) ?: break
        out.append(input, lastMatchEnd, match[0])
        // Go does not replace an empty match right after the previous match.
        if (match[1] > lastMatchEnd || match[0] == 0) expand(out, template, input, match)
        lastMatchEnd = match[1]
        searchPos = if (match[1] > searchPos) match[1] else nextCodePoint(input, searchPos)
    }
    out.append(input, lastMatchEnd, input.length)
    return out.toString()
}

/**
 * Go's `Expand`. `$$` is a `$`. `$name` and `${name}` are the text of a group, by number or by name. A name is the
 * longest sequence of letters, digits and `_`, so `$1x` is the group with the name `1x`. A group that does not exist
 * or that is not part of the match gives "". A `$` without a valid name stays as it is.
 */
private fun CompiledRegex.expand(out: StringBuilder, template: String, input: String, match: IntArray) {
    var i = 0
    while (i < template.length) {
        val dollar = template.indexOf('$', i)
        if (dollar < 0) break
        out.append(template, i, dollar)
        i = dollar + 1
        if (i < template.length && template[i] == '$') {
            out.append('$')
            i++
            continue
        }
        val braced = i < template.length && template[i] == '{'
        val nameStart = if (braced) i + 1 else i
        var nameEnd = nameStart
        while (nameEnd < template.length) {
            val cp = template.codePointAt(nameEnd)
            if (!Character.isLetter(cp) && !Character.isDigit(cp) && cp != '_'.code) break
            nameEnd += Character.charCount(cp)
        }
        if (nameEnd == nameStart || braced && (nameEnd >= template.length || template[nameEnd] != '}')) {
            out.append('$')
            continue
        }
        i = if (braced) nameEnd + 1 else nameEnd
        val group = group(template.substring(nameStart, nameEnd))
        if (group >= 0 && match[2 * group] >= 0) out.append(input, match[2 * group], match[2 * group + 1])
    }
    out.append(template, i, template.length)
}

/** The number of the group that `$name` names in Go, or -1. A number has 1 to 9 ASCII digits and no leading zero. */
private fun CompiledRegex.group(name: String): Int {
    val isNumber = name.all { it in '0'..'9' } && (name.length == 1 || name[0] != '0') && name.length <= 9
    return if (isNumber) name.toInt().takeIf { it < groupNames.size } ?: -1 else groupNames.indexOf(name)
}

/** The index after the code point at [pos], or `pos + 1` at the end of [input]. */
private fun nextCodePoint(input: String, pos: Int) = if (pos < input.length) input.offsetByCodePoints(pos, 1) else pos + 1

/** Go's `QuoteMeta`: a pattern that matches [text] literally. */
internal fun quoteMeta(text: String): String = text.replace(Regex("""[\\.+*?()|\[\]{}^$]""")) { "\\" + it.value }
