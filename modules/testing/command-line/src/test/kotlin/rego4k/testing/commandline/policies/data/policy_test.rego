package data_test

test_json if {
	data.fixtures.value == 42
}

test_yaml if {
	data.fixtures.yaml_value == "yes"
}

test_root if {
	data.top == true
}

test_nested if {
	data.fixtures.deeper.n == 1
}
