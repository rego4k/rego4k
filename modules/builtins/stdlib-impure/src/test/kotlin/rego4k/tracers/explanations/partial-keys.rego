# A partial set and a partial object read with a key, so OPA unifies the key with the head of each rule.
# query: data.app.users.bob; data.app.roles["admin"]; data.app.roles.missing
package app

users.alice := {"role": "admin"}

users.bob := {"role": "dev"}

users[name] := {"role": "guest"} if some name in ["eve"]

roles contains "admin"

roles contains "dev"

roles contains r if r := "guest"
