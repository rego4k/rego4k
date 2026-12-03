# example guide-hours
package hours

working_hours if {
	[hour, _, _] := time.clock([time.now_ns(), "Europe/London"])
	hour >= 9
	hour < 18
}

test_working_hours if working_hours
# example end
