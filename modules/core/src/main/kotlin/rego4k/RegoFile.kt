package rego4k

/** The source text of a Rego module file, for example `package authz\n\nallow if input.admin\n`. */
data class RegoFile(val source: String)
