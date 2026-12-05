package p

instances[id] := ret if {
	a := input.resources["aws_db_instance"]
	ret := a[id]
}

instances[id] := ret if {
	c := input.resources["aws_rds_cluster"]
	ret := c[id]
}
