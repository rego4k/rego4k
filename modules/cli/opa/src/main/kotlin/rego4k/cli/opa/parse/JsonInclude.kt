package rego4k.cli.opa.parse

/**
 * The optional elements of the AST of `parse`, as the flag `--json-include` gives them: the [locations] of the nodes,
 * and the [comments]. By default, the AST has the comments and no locations. The format `pretty` shows no locations.
 */
class JsonInclude(val locations: Boolean, val comments: Boolean) {
    companion object {
        /**
         * The elements of the value of `--json-include`, as OPA reads it. The value is a list with commas, for example
         * `locations,-comments`. A `-` before an option excludes the element. OPA finds an option by the end of the item,
         * so `xlocations` is `locations`. An unknown option has no effect, and the last item for an element applies.
         */
        fun of(value: String): JsonInclude {
            var locations = false
            var comments = true
            for (option in value.split(",")) {
                val include = !option.startsWith("-")
                if (option.endsWith("locations")) locations = include
                if (option.endsWith("comments")) comments = include
            }
            return JsonInclude(locations, comments)
        }
    }
}
