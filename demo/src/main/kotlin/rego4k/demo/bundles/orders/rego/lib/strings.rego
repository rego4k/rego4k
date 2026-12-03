package lib.strings

# True if the text starts with one of the prefixes.
has_any_prefix(text, prefixes) if {
	some prefix in prefixes
	startswith(text, prefix)
}

# The text in lower case, without spaces at its ends.
normalized(text) := lower(trim_space(text))

# The parts of a path, without empty parts.
path_parts(path) := [part | some part in split(path, "/"); part != ""]
