package kinds

# example builtins-kinds-rules
expired if time.now_ns() > input.token.exp * 1000000000                  # reads the time of the query
late if time.clock([time.now_ns(), "America/Mexico_City"])[0] >= 18      # also reads the time zone data
ticket := uuid.rfc4122("ticket")                                         # reads a random value
# example end
