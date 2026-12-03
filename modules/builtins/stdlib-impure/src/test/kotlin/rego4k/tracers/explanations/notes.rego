# The builtin trace gives a note, and print evaluates its arguments.
# query: data.app.p
# input: {"name": "bob"}
package app

p if {
	trace(sprintf("hello %v", [input.name]))
	print("name", input.name)
	trace("done")
}
