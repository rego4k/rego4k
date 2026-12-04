# Functions for the text of the requests.
package lib.text

# The text in lower case, without spaces at its ends.
normalized(text) := lower(trim_space(text))

# True if the text starts with one of the prefixes.
has_any_prefix(text, prefixes) if {
	some prefix in prefixes
	startswith(text, prefix)
}

# True if the path matches the pattern. A `*` matches one part of the path.
path_matches(pattern, path) if glob.match(pattern, ["/"], path)

# The parts of a path, without empty parts.
path_parts(path) := [part | some part in split(path, "/"); part != ""]

# The first four characters of the text, then `****`.
masked(text) := concat("", [substring(text, 0, 4), "****"])
