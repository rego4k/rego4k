# A rule with a constant value stops at its first solution, and a rule with other values does not.
# query: data.app.any_admin; data.app.first_role
# input: {"roles": ["dev", "admin", "admin"]}
package app

any_admin if {
	some r in input.roles
	r == "admin"
}

first_role := r if {
	some r in input.roles
	r == "dev"
}
