# A comprehension with an unknown: the evaluator saves it.
# query: data.example.allow == true
# unknowns: input.document
# input: {"tag": "x"}
package example

allow if {
	tags := [t | some t in input.document.tags; t == input.tag]
	count(tags) > 0
}
