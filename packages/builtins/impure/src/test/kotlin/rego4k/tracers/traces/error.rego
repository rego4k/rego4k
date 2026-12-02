# An error of a builtin stops the evaluation. The error is the last event.
# query: data.app.ratio
# input: {"a": 1, "b": 0}
package app

ratio := input.a / input.b
