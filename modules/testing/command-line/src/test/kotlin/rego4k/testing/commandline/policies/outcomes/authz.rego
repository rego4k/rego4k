package authz

allow if {
	input.user == "alice"
}
