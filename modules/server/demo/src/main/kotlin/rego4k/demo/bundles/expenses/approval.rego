# The approval of an expense. The policy asks the staff directory for the employee with `http.send`. The
# builtin is impure: the response depends on the directory, so nobody can reproduce the decision from its input
# and data alone.
package expenses.approval

response := http.send({
	"method": "GET",
	"url": concat("/", [data.expenses.directory, "employees", input.expense.employee]),
})

employee := response.body if response.status_code == 200

default allow := false

allow if count(reasons) == 0

reasons contains "the employee is not in the directory" if not employee

reasons contains sprintf("only %s, the manager of %s, can approve", [employee.manager, input.expense.employee]) if {
	input.expense.approver != employee.manager
}

reasons contains sprintf("the amount is more than the limit of %d", [data.expenses.limit]) if {
	input.expense.amount > data.expenses.limit
}

decision := {"allow": allow, "reasons": reasons}
