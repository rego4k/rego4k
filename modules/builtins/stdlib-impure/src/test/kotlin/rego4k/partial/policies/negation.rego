# A negation of an unknown: the evaluator saves the complement, or a support rule.
# query: data.example.allow == true
# unknowns: input.document
# input: {"user": "alice"}
package example

allow if {
	not input.document.deleted
	input.document.owner == input.user
}

allow if {
	not hidden
	input.document.public
}

hidden if input.document.status == "draft"

hidden if input.document.status == "archived"
