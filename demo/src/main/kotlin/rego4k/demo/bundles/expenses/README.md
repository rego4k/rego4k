# Expense approval with http.send

An expense needs the approval of the manager of the employee. The policy asks the staff directory for the manager with http.send. The demo answers http.send in memory: alice and bob report to carol, and carol reports to erin. The server does not sign the decision, because http.send is impure.
