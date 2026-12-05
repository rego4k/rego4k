# query: data.p.allow
package p

allow if not blocked

blocked if {
	every x in input.xs {
		x == 1
	}
}
