package app.policy

import rego.v1

deny contains msg if {
	input.user == "eve"
	msg := "eve is denied"
}
