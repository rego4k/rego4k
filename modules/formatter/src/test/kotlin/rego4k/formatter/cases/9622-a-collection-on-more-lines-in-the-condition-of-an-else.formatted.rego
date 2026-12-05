package p

import rego.v2

foo(x) := input.foo if {
	input.foo == 3
} else := input.bar if input.bar in {"null", "number", "string", x, input.x, [1]}
