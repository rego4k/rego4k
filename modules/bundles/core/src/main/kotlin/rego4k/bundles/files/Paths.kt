package rego4k.bundles.files

import rego4k.bundles.errors.BundleException

/**
 * The shortest path that names the same file as [path], as Go's `path.Clean` gives it, but with no `.` for an empty path.
 * It removes each empty name and each `.`, and each `..` with the name before it: `a//./b/../c` is `a/c`.
 */
fun cleanPath(path: String): String {
    val rooted = path.startsWith("/")
    val names = ArrayDeque<String>()
    for (name in path.split('/')) {
        when {
            name.isEmpty() || name == "." -> {}
            name != ".." -> names.addLast(name)
            names.isNotEmpty() && names.last() != ".." -> names.removeLast()
            !rooted -> names.addLast(name)
        }
    }
    return (if (rooted) "/" else "") + names.joinToString("/")
}

/**
 * True if [path] is the file [name] at the root of a bundle, for example `.manifest` or `./.manifest`.
 * If [path] has the name [name] in an other directory, for example `x/.manifest`, this function throws a
 * [BundleException], as OPA does.
 */
fun isRootFile(path: String, name: String): Boolean {
    if (path.substringAfterLast('/') != name) return false
    if (cleanPath("/$path") != "/$name") throw BundleException("bundle file \"$path\" must be at the bundle root")
    return true
}

/**
 * True if [path] is an example input: a file `<name>.input.json` in a directory `examples`, at any depth. For example,
 * `examples/admin.input.json` and `billing/examples/large.input.json`. This is a convention of rego4k. OPA ignores such
 * a file. The policy debugger offers each example input as an input of a query.
 */
fun isExampleInput(path: String): Boolean {
    val names = path.split('/')
    return names.size >= 2 && names[names.size - 2] == "examples" && names.last().endsWith(".input.json")
}

/**
 * True if [path] is the description of an example input: a Markdown file `<name>.md` in a directory `examples`, at any
 * depth, next to the example input `<name>.input.json`. For example, `billing/examples/large.md` describes
 * `billing/examples/large.input.json`. This is a convention of rego4k. OPA ignores such a file.
 */
fun isExampleDescription(path: String): Boolean {
    val names = path.split('/')
    return names.size >= 2 && names[names.size - 2] == "examples" && names.last().endsWith(".md")
}
