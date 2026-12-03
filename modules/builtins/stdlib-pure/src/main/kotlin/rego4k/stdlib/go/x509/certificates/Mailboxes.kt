package rego4k.stdlib.go.x509.certificates

import rego4k.stdlib.go.x509.domainNameValid
import rego4k.optins.Rego4kVolatile

/** Go's `rfc2821Mailbox`: the local part and the domain of an email address. */
@Rego4kVolatile class Mailbox(val local: String, val domain: String)

/** The characters of an atom of RFC 2822, Section 3.2.4, and the period. */
private const val ATEXT = "!#$%&'*+-/=?^_`{|}~."

/**
 * crypto/x509's `parseRFC2821Mailbox`: the local part and the domain of [mailbox], or null if it is not valid. The
 * local part is a quoted string or atoms. The domain is valid for `domainNameValid` and has no `@`.
 */
@Rego4kVolatile fun parseRfc2821Mailbox(mailbox: String): Mailbox? {
    if (mailbox.isEmpty()) return null
    val local = StringBuilder()
    var i = 0
    if (mailbox[0] == '"') {
        i = 1
        while (true) {
            if (i >= mailbox.length) return null
            val c = mailbox[i++].code
            when {
                c == '"'.code -> break
                c == '\\'.code -> {
                    if (i >= mailbox.length) return null
                    val next = mailbox[i].code
                    if (next == 11 || next == 12 || next in 1..9 || next in 14..127) local.append(mailbox[i++]) else return null
                }
                c == 11 || c == 12 || c == 32 || c == 33 || c == 127 || c in 1..8 || c in 14..31 || c in 35..91 || c in 93..126 -> local.append(c.toChar())
                else -> return null
            }
        }
    } else {
        while (i < mailbox.length) {
            var c = mailbox[i]
            if (c == '\\') {
                i++
                if (i >= mailbox.length) return null
                c = mailbox[i]
            } else if (!(c in '0'..'9' || c in 'a'..'z' || c in 'A'..'Z' || c in ATEXT)) {
                break
            }
            local.append(c)
            i++
        }
        if (local.isEmpty() || local.startsWith('.') || local.endsWith('.') || local.contains("..")) return null
    }
    if (i >= mailbox.length || mailbox[i] != '@') return null
    val domain = mailbox.substring(i + 1)
    return if (domainNameValid(domain, false) && '@' !in domain) Mailbox(local.toString(), domain) else null
}
