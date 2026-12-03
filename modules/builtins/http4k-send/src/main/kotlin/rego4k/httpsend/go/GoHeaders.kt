package rego4k.httpsend.go

import rego4k.optins.Rego4kVolatile

/** Go's rules for the names of HTTP headers (`net/textproto`). */
@Rego4kVolatile object GoHeaders {
    /**
     * Go's `http.CanonicalHeaderKey`: the first letter and each letter after a hyphen in upper case, the other letters
     * in lower case, for example `Content-Type` for `content-TYPE`. A name with a character that is not a token
     * character, for example a space, stays the same.
     */
    fun canonicalKey(name: String): String {
        if (!name.all { it in TOKEN_SYMBOLS || it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' }) return name
        val sb = StringBuilder(name.length)
        var upper = true
        for (c in name) {
            sb.append(if (upper) c.uppercaseChar() else c.lowercaseChar())
            upper = c == '-'
        }
        return sb.toString()
    }

    private const val TOKEN_SYMBOLS = "!#$%&'*+-.^_`|~"
}
