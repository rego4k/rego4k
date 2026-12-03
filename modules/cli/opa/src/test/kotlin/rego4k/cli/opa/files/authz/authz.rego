package authz

default allow := false

allow if input.user == "alice"

roles contains r if some r in data.roles[input.user]

deny contains msg if {
	not allow
	msg := sprintf("%s is not allowed", [input.user])
}
