package notes_test

test_trace if {
	trace("a note")
	x := 1
	trace(sprintf("x is %v", [x]))
	x == 2
}

test_trace_passes if {
	trace("only a note")
}
