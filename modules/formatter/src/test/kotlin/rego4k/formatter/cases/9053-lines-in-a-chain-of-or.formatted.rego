package p

import rego.v2

fmt if {
	{ input.foo.bar.baz.a } or
		{ input.foo.bar.baz.b } or
		{ input.foo.bar.baz.c }
}
