# The authorization of the HTTP API of the platform. The API gateway sends each request.
package api.authz

import data.lib.audit
import data.lib.roles
import data.lib.text

# The decision for the gateway, with a record for the audit log.
decision := {
	"allow": allow,
	"roles": granting_roles,
	"audit": object.union(audit.record("api/authz", input.user, allow), {"request": audit.redacted(input)}),
}

default allow := false

# Each user can call the public paths, for example the health check.
allow if text.has_any_prefix(input.path, data.api.authz.public_prefixes)

# An admin can call each path.
allow if roles.is_admin(input.user)

# A role of the user permits the method on the path.
allow if count(granting_roles) > 0

# The roles of the user that permit the method on the path.
granting_roles contains role if {
	some role in input.user.roles
	some permission in data.api.authz.permissions[role]
	permission.method == input.method
	text.path_matches(permission.path, input.path)
}

# The number of requests in a minute that the gateway lets the user send. The gateway gets it from
# `api/authz/rate_limit` when the user logs in, not with each request.
default rate_limit := 60

rate_limit := 600 if roles.has_role(input.user, "service")
