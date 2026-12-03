package discount_test

import data.discount

test_member_gets_ten_percent if {
	discount.percent == 10 with input as {"member": true}
}

test_others_get_nothing if {
	discount.percent == 0 with input as {"member": false}
}

test_bulk[tc.note] if {
	some tc in [
		{"note": "small order", "items": 5, "percent": 0},
		{"note": "large order", "items": 100, "percent": 5},
	]
	discount.bulk == tc.percent with input as {"items": tc.items}
}

todo_test_vouchers if {
	discount.voucher
}
