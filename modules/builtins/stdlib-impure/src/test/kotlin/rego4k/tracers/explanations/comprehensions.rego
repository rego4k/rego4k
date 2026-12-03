# Array, set and object comprehensions in a rule and in the query.
# query: x := [n | some n in input.xs; n > 1]; y := {n | some n in input.xs}; z := {k: v | some k, v in data.app.m}; data.app.o
# input: {"xs": [1, 2, 3]}
package app

m := {"a": 1, "b": 2}

o := {k: count(v) | some k, v in {"x": [1], "y": [1, 2]}}
