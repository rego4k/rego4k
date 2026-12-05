# query: data.mwe.p
# unknowns: input.x
# input: {"y": 2}
package mwe

input_copy[k] := v if some k, v in input

p if data.mwe.q == true with input as input_copy

q if input.x == 1
