package refs_test

a.test_in_ref if {
	true
}

a.b.test_deep if {
	false
}

test_x.y if true

group["test_quoted"] if true
