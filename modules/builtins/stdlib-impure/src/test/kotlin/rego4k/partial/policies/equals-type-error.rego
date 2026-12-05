# OPA's partial evaluation examines `a == b` as `a = b`. Thus two objects with other keys are a type error.
# query: {"a": 1} == {"b": 1}
# unknowns: input
package example
