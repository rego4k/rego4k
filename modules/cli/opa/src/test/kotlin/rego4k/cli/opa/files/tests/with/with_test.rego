package with_test

import data.config

allowed if input.role in config.roles

test_input if {
	allowed with input as {"role": "admin"} with data.config.roles as ["admin"]
}

test_data_fails if {
	allowed with input as {"role": "user"} with data.config.roles as ["admin"]
}

test_builtin_mock if {
	count([1, 2, 3]) == 7 with count as 7
}

test_not if {
	not allowed with input as {"role": "user"}
}
