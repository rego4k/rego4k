package rego4k.httpsend.go

/** The error of a port of a Go function. The message is Go's message, for example `strconv.ParseBool: parsing "x": invalid syntax`. */
internal class GoError(message: String) : Exception(message)
