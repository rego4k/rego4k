package questions

# example builtins-same-question
token_valid if time.now_ns() < input.token.exp * 1000000000             # the clock moved on

on_call if http.send({"method": "GET", "url": "https://rota.example/today"}).body.on_call  # the rota changed

working_hours if time.clock([time.now_ns(), "Europe/London"])[0] < 18   # the time zone data changed
# example end
