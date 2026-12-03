# A query of a whole package reads each rule of the package.
# query: data.app
# input: {"n": 2}
package app

double := input.n * 2

halves contains h if {
	some i in numbers.range(1, input.n)
	h := i / 2
}

default flag := false
