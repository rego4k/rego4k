# A complete rule with else branches, and a function with else branches and a default.
# query: data.app.grade; data.app.size(3); data.app.size(30); data.app.size(-1)
# input: {"score": 75}
package app

grade := "A" if input.score >= 90
else := "B" if input.score >= 80
else := "C"

default size(_) := "none"

size(x) := "small" if {
	x >= 0
	x < 10
} else := "large" if x >= 10
