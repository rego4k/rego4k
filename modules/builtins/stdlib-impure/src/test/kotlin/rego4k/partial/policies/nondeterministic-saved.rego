# By default, the evaluator saves each call of a nondeterministic builtin, even when its operands are known.
# query: data.example.allow == true
# unknowns: input.document
# input: {"user": "alice"}
package example

allow if {
	time.now_ns() > 0
	input.document.owner == input.user
}
