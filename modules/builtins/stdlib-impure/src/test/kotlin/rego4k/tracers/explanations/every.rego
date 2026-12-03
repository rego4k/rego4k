# Every over an array, an object and a set, and an every that fails.
# query: data.app.all_positive; data.app.all_big; data.app.keys_short
# input: {"xs": [1, 2, 3], "m": {"a": 1, "bb": 2}}
package app

all_positive if every x in input.xs { x > 0 }

all_big if every x in input.xs { x > 1 }

keys_short if every k, v in input.m {
	count(k) < 3
	v > 0
}
