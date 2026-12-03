# example shaking-after-policy
package authz

import data.lib.roles

allow if roles.is_admin(input.user)
# example end
