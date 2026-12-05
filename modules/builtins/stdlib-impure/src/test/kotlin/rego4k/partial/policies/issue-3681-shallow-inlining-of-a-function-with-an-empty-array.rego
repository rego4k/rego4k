# query: data.x.p
# options: --shallow-inlining
package x

p if {
	y = f(1)
	count(y)
}

f(x) := [] if {
	_ = input
}
