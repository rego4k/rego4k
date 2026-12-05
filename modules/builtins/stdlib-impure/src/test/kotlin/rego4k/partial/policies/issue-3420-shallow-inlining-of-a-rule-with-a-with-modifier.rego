# query: data.test.p = a
# options: --shallow-inlining
package test

p contains x if q[x]

q contains 7 if {
	false with data.foo as {}
}
