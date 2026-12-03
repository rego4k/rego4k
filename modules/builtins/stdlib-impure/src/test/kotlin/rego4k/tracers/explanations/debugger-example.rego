# The example of the debugger, with base data.
# query: x := data.app
# input: {"user": {"roles": ["dev", "admin"]}, "items": [{"id": "a", "price": 5}, {"id": "b", "price": 500}]}
# data: {"admins": ["admin"]}
package app

default allow := false

allow if {
	some role in input.user.roles
	role in data.admins
}

deny contains msg if {
	some item in input.items
	item.price > 100
	msg := sprintf("item %s costs too much", [item.id])
}
