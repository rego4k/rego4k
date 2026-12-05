# The name of a rule in a head: the evaluator evaluates the rule, as for its full ref.
# query: x = data.example.roles; y = data.example.level(1); z = data.example.owners
# unknowns: input
package example

admin := "admin"

editor := "editor" if input.editor

roles := [admin, editor]

level(n) := {"role": admin, "n": n} if n > 0

owners := {admin | input.owner}
