# A complete rule with a default, a partial set, a function and not.
# query: data.app.allow; data.app.deny[x]
# input: {"user": "alice"}
package app

default allow := false

allow if {
	input.user == "alice"
	some r in data.app.roles
	r == "admin"
}

roles contains "admin"
roles contains "dev"

f(x) := y if { y := x + 1 }

deny contains msg if {
	not input.ok
	msg := sprintf("no %v", [f(1)])
}
