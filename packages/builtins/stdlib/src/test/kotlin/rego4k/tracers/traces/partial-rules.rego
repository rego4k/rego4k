# A partial set and a partial object: each solution gives a member or a value at a key.
# query: data.app
# input: {"items": [{"id": "a", "price": 5}, {"id": "b", "price": 50}]}
package app

expensive contains item.id if {
	some item in input.items
	item.price > 10
}

prices[item.id] := item.price if some item in input.items
