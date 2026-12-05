# query: data.bug.p.q[x]
# options: --shallow-inlining
package bug

p.q[x] := y if {
	x := input.x
	y := input.y
}

allow if p.q.foo
