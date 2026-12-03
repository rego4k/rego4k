package authz

late if time.clock([time.now_ns(), "America/Mexico_City"])[0] >= 18

token_valid if time.now_ns() < input.token.exp * 1000000000
