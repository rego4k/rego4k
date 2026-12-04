package kinds

# example builtins-kinds-rules
# reads the time of the query
expired if time.now_ns() > input.token.exp * 1000000000
# also reads the time zone data
late if time.clock([time.now_ns(), "America/Mexico_City"])[0] >= 18
# reads a random value
ticket := uuid.rfc4122("ticket")
# example end
