# The type check of the residual queries: a body with a type error is never true, so the evaluator drops it.
# query: data.example.allow == true
# unknowns: input.document
# data: {"none": null, "tags": ["a", "b"]}
package example

allow if {
	parts := split(input.document.path, "/")
	parts[0] == data.none
}

allow if {
	parts := split(input.document.path, "/")
	parts[0] == "public"
}

allow if {
	some tag in data.tags
	tag == input.document.tag
	count(tag) == data.none
}

level := input.document.level

allow if {
	not denied
	input.document.public
}

denied if {
	parts := split(input.document.owner, "@")
	parts[1] == data.none
}

denied if input.document.deleted
