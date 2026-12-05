# query: data.repro.p = true
# unknowns: input.x[_]
# input: {"x": [{"a": 2}]}
package repro

p if input.x[0].a == 1
