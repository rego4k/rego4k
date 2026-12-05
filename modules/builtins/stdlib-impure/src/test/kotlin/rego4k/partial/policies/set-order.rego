# The items of a set are in OPA's order: a ref comes before an object.
# query: x := {data.example.o, input} & {{true}}
# unknowns: input
package example

o := {"p": 0}
