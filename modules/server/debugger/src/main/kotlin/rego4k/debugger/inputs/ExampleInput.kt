package rego4k.debugger.inputs

/**
 * An example input of the files of the page (see [exampleInputs]): its [name], the [text] of the input as JSON, and its
 * [description] in Markdown, or null if it has none.
 */
data class ExampleInput @JvmOverloads constructor(val name: String, val text: String, val description: String? = null)
