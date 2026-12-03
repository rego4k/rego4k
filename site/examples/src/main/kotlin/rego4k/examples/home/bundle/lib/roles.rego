# example shaking-before-roles
package lib.roles

is_admin(user) if user in data.roles.admins

can_audit(user) if user in data.roles.auditors
# example end
