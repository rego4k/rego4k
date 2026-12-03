# A function with an else branch, and a ref into data with a key from the input.
# query: x := data.app.grade(input.score); y := data.app.roles[input.user]
# input: {"score": 85, "user": "bob"}
package app

grade(score) := "A" if score >= 90
else := "B" if score >= 80
else := "C"

roles := {"alice": "admin", "bob": "dev"}
