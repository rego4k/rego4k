# METADATA
# title: Locations
# description: A module with each kind of node, for `opa parse --json-include locations`.
package locations["a-b"].c

import future.keywords.not
import input.user as u

# METADATA
#title: The default
default allow := false

allow if {
	some role in u.roles # a comment after a node
	role == "admin"
	not u.blocked
	not { u.x; u.y }
}

greeting := $"héllo {u.name} 😀 {upper(u.name) with input as {}}" if u.name

raw := $`a
{1 + 2}` if true

	tabbed := [1,
		-u.n,
	  "ü"]

grade(score) := "A" if score >= 90 else := "B" if score >= 80 else if { true }

f(_, y) := y if { y > 0 } { y < -10 }

names contains n if some n, _ in {"a": 1}

pairs contains [k, v] if {
	some k, v in u.attrs
	every x in [1, 2] { x > 0 }
}

declared if {
	some i, j
	[1][i] == [[2]][_][j]
}

objects := {k: v | some k, v in u.attrs; k != ""}

first := [x | x := [1][_]][0]

with_mock if allow with input.user as {"roles": ["admin"]} with data.x as 1

q.r[s] := 1 if s := "t"
