package p

test_unknown_rules if {
	report := prepared.prepare.validate.unknown
		with data.eval.params.enable as ["foo"]
		# qux is the only known rule
with 		data.internal.rules as {"bugs": {"qux": {}}}

	report == {"unknown rule: foo"}
}
