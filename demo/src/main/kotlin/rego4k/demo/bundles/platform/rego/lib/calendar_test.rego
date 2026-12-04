package lib.calendar_test

import data.lib.calendar

test_days_between if calendar.days_between("2026-12-01T12:00:00Z", "2026-12-04T11:00:00Z") == 2

test_a_saturday_is_a_weekend if calendar.is_weekend("2026-12-05T10:00:00Z")

test_the_last_hour_is_not_within_the_hours if not calendar.within_hours("2026-12-04T16:00:00Z", 9, 16)
