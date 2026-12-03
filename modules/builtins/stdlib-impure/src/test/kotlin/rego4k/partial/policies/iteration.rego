# Iteration over known data, with conditions on an unknown input.
# query: data.example.allow == true
# unknowns: input.document
# input: {"user": "bob"}
# data: {"roles": {"bob": ["reader", "writer"], "carol": ["admin"]}, "grants": {"reader": "read", "writer": "write", "admin": "all"}}
package example

allow if {
	some role in data.roles[input.user]
	input.document.action == data.grants[role]
}
