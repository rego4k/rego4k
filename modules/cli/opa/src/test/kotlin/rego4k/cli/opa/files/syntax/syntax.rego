# A module with each kind of node, for `opa parse`.
package syntax.kinds

import data.roles as r
import input.user

default level := 0

# The level of a user.
level := 2 if user.admin

level := 1 if {
	some role in r[user.name]
	role == "editor"
} else := -1 if {
	not user.name
}

names := {n | some n, _ in r}

counts := {k: count(v) | some k, v in r}

firsts := [x | x := r[_][0]]

all_short if every name, _ in r {
	count(name) < 10
}

double(x) := y if y := x * 2

paths.a.b[key] := value if {
	some key, value in {"z": 1, "a": [1, {2, 3}], "<b>": null, 1: true}
}

message := sprintf("%s has %d%% of %v", ["x", 5, "<&>"])

with_mock if level == 2 with input.user as {"admin": true}

either if {
	user.admin
	r.x != r.y
}

single[x] if some x in [1, 2]

keyed[x] := 1 if x := "a"

nested.value := 3

nothing := null
