package authz

import data.roles

default allow := false

allow if input.user in roles.admin.users
