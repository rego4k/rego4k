# The data-filtering example of OPA's documentation: the owner or a public document.
# query: data.example.allow == true
# unknowns: input.document
# input: {"user": "alice", "method": "GET"}
package example

allow if {
	input.method == "GET"
	input.document.owner == input.user
}

allow if {
	input.method == "GET"
	input.document.public == true
}
