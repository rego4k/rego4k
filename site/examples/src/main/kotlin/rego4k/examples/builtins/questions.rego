package questions

# example builtins-same-question
# the clock moved on
token_valid if time.now_ns() < input.token.exp * 1000000000

# the rota changed
on_call if http.send({
	"method": "GET",
	"url": "https://rota.example/today",
}).body.on_call

# the time zone data changed
working_hours if time.clock([time.now_ns(), "Europe/London"])[0] < 18
# example end
