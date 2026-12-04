# Functions for the timestamps of the requests. A timestamp is in RFC 3339, for example `2026-12-04T10:30:00Z`.
package lib.calendar

# The number of nanoseconds in a day.
day_ns := ((24 * 60) * 60) * 1000000000

# The time of the timestamp in nanoseconds since the epoch.
ns(timestamp) := time.parse_rfc3339_ns(timestamp)

# True if the first timestamp is before the second.
before(first, second) if ns(first) < ns(second)

# The number of whole days from the first timestamp to the second.
days_between(first, second) := floor((ns(second) - ns(first)) / day_ns)

# True if the timestamp is on a Saturday or a Sunday, in UTC.
is_weekend(timestamp) if time.weekday(ns(timestamp)) in {"Saturday", "Sunday"}

# True if the hour of the timestamp, in UTC, is from the first hour to before the last hour.
within_hours(timestamp, first, last) if {
	[hour, _, _] := time.clock(ns(timestamp))
	first <= hour
	hour < last
}

# True if the timestamp is in the period, from its `start` to before its `end`.
within_period(timestamp, period) if {
	ns(period.start) <= ns(timestamp)
	ns(timestamp) < ns(period.end)
}
