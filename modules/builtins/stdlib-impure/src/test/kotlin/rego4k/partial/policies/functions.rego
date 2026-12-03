# Functions with an unknown argument: the evaluator inlines them.
# query: data.example.allow == true
# unknowns: input.document
# input: {"user": "alice", "groups": ["admins", "staff"]}
package example

owner(doc) := doc.owner

in_group(doc, group) if doc.group == group

allow if owner(input.document) == input.user

allow if {
	some group in input.groups
	in_group(input.document, group)
}
