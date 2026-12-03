# The example of OPA's documentation of partial evaluation: a clearance level and the reports in the data.
# query: data.example.allow == true
# unknowns: data.reports
# input: {"subject": {"clearance_level": 4}}
package example

allow if {
	input.subject.clearance_level >= data.reports[_].clearance_level
}
