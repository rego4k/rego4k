# query: data.x.f(input)
package x

f(y) if {
	every a in input.a {
		every b in input.b {
			b > a
			y
		}
	}
}
