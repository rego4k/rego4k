# The option --shallow-inlining: the evaluator inlines no rule that depends on an unknown, and does no copy propagation.
# query: data.example.allow == true
# unknowns: input.document
# input: {"user": "alice", "groups": ["admins"]}
# options: --shallow-inlining
package example

allow if is_owner

allow if {
	some group in input.groups
	in_group(input.document, group)
}

allow if {
	x := input.document.level
	x > 2
	not hidden
}

allow if input.user in admins

is_owner if input.document.owner == input.user

in_group(doc, group) if doc.group == group

hidden if input.document.status == "draft"

admins := {"alice", "bob"}
