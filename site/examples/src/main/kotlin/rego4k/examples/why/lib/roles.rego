# example why-lib-roles
# The shaken bundle keeps this file without `can_audit`:
# lib/roles.rego
package lib.roles

# reachable: authz.allow calls it
is_admin(user) if user in data.roles.admins
# not reachable
can_audit(user) if user in data.roles.auditors
# example end
