# query: data.test.allow == true
# unknowns: input.project
# input: {"subject": {"on_duty": true}}
package test

default allow := false

allowed(_) if input.subject.on_duty

allow if allowed(input.project)
