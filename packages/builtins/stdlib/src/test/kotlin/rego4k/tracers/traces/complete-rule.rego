# A complete rule that reads the input, a unification, and the backtrack over the users.
# query: data.app.allow
# input: {"user": "bob", "users": [{"name": "alice", "admin": true}, {"name": "bob", "admin": true}]}
package app

default allow := false

allow if {
	some u in input.users
	u.name == input.user
	u.admin
}
