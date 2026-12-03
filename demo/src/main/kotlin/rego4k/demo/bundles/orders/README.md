# Order approval with a shared library

A purchasing system asks if a user can place an order. The bundle has a shared library of roles, money and strings, and the decision uses only a few of its rules. Tree shaking removes the other rules, the unused library module, the tests and the data that the decision does not read.
