package rego4k.bundles

/** The bundle of the text [files], by path. A test can replace a file of a map with `+`. */
internal fun bundleOf(files: Map<String, String>): Bundle = Bundle.of(files.map { (path, text) -> path to text.toByteArray() })
