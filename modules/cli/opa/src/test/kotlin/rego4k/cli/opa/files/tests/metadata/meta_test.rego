package meta_test

# METADATA
# title: A test with metadata
test_metadata if {
	rego.metadata.rule().title == "A test with metadata"
}
