# A comprehension, every, not and with.
# query: data.app.ok
# input: {"xs": [1, 2, 3], "blocked": false}
package app

doubled := [y | some x in input.xs; y := x * 2]

ok if {
	every x in doubled { x > 1 }
	not input.blocked
	small with input.xs as [1]
}

small if count(input.xs) < 2
