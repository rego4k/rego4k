# query: data.res.allow
# unknowns: data.project.user_roles
# input: {"user": {"name": "jared"}, "res": {"type": "project"}}
package res

allow if has_role

has_role if {
	user_role := data[input.res.type].user_roles[_]
	user_role.user_name == input.user.name
}
