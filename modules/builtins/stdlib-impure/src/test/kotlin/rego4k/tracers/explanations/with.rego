# The with modifier replaces the input, the data and a function.
# query: data.app.check
# input: {"user": "alice"}
package app

admins := {"alice", "carol"}

is_admin(u) if admins[u]

mock(_) := false

check if {
	is_admin(input.user)
	not is_admin(input.user) with is_admin as mock
	is_admin("bob") with data.app.admins as {"bob"}
	x := input.user with input.user as "dave"
	x == "dave"
}
