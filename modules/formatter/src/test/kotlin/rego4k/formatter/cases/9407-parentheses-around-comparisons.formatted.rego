package p

r := {"verdict": "vetoed"}
entry := ["POST"]
profile := "bb-block"
body if {
	(r.verdict == "permitted") == (entry[0] == "GET")
}

head := (profile in {"default", "bb-public"}) == false
n := ((1 + 2) * 3) - (4 - 5)
