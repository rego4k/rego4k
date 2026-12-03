# every with an unknown domain is saved, and every with a small known domain is unrolled.
# query: data.example.allow == true
# unknowns: input.document
# input: {"banned": ["secret", "private"]}
package example

allow if {
	every t in input.document.tags {
		t != "secret"
	}
}

allow if {
	every b in input.banned {
		input.document.label != b
	}
}
