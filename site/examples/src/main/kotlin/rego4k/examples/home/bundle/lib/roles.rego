# example home-lib-roles
package lib.roles

is_admin(user) if user in data.roles.admins     # kept: authz.allow calls it
can_audit(user) if user in data.roles.auditors  # removed: not reachable
# example end
