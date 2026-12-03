package rego4k.httpsend.go

import rego4k.optins.Rego4kVolatile

/** The error of a port of a Go function. The message is Go's message, for example `strconv.ParseBool: parsing "x": invalid syntax`. */
@Rego4kVolatile class GoError(message: String) : Exception(message)
