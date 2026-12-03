# example why-lib-roles
# lib/roles.rego                                # The shaken bundle keeps this file without `can_audit`:
package lib.roles

is_admin(user) if user in data.roles.admins     # reachable: authz.allow calls it
can_audit(user) if user in data.roles.auditors  # not reachable
# example end
