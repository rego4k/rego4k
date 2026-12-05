package p
import rego.v2
test_foo if {
	some name, snippet in {
		# "declaration": "fn(x|) := x.y",
		# "use in the body": "fn(x) := y if y := x|.y",
	}
}
