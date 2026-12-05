# query: data.play.test
# unknowns: data.tables
package play

u contains {"a": a} if some {"a": a} in data.tables.x

b contains {"a": a} if {
	some {"a": a} in data.tables.x
	films := [1 | u[{"a": a}]]
}

test contains {"a": a} if b[{"a": a}]
