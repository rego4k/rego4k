# The option --nondeterminstic-builtins: the evaluator calls a nondeterministic builtin if its operands are known.
# query: data.example.allow == true
# unknowns: input.document
# input: {"user": "alice"}
# options: --nondeterminstic-builtins
package example

allow if {
	time.now_ns() > 0
	input.document.owner == input.user
}

allow if rand.intn("seed", 1) < input.document.level
