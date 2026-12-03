# A builtin error makes the call undefined, so the expression fails.
# query: data.app.p
# input: {"s": "x"}
package app

default p := "fallback"

p := n if n := to_number(input.s)
