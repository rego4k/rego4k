# The rule index skips the rules whose conditions on the input cannot hold, also an else branch.
# query: data.app.allow
# input: {"role": "admin"}
package app

allow if input.role == "admin"

allow if input.role == "owner"

allow if input.role == "guest"
else := false if input.role == "user"
