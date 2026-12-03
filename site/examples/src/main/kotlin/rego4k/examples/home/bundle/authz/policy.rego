# example shaking-before-policy
package authz

import data.lib.roles

allow if roles.is_admin(input.user)

audit if roles.can_audit(input.user)
# example end
