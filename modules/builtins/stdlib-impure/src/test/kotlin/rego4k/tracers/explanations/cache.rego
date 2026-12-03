# The value of a rule in the cache, and the keys of a partial set.
# query: data.b.q
package b

p := 1

s contains 1
s contains 2

q if {
	p == 1
	p == 1
	s[1]
	s[2]
	s[_] == 2
}

