# Role-based access control for the HTTP API of a reports service.
# data.httpapi.users gives the roles of each user. data.httpapi.roles gives the permissions of each role:
# a method and a glob for the path.
package httpapi.authz

default allow := false

# A user can call an endpoint if a role of the user permits the method and the path.
allow if {
	some permission in permissions
	permission.method == input.method
	glob.match(permission.path, ["/"], input.path)
}

# A user can always read the profile of that user.
allow if {
	input.method == "GET"
	input.path == concat("/", ["", "users", input.user])
}

# The permissions of all the roles of the user.
permissions contains permission if {
	some role in roles
	some permission in data.httpapi.roles[role]
}

roles := object.get(data.httpapi.users, [input.user, "roles"], [])

# The decision that the API gateway asks for.
decision := {"allow": allow, "roles": roles}
