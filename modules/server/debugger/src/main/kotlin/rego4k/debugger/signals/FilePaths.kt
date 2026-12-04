package rego4k.debugger.signals

import rego4k.optins.Rego4kVolatile

/**
 * Why the [path] cannot be the path of a new file next to the [files], or null if it can. The path comes from the
 * user, for a new file or a rename. It must be inside the bundle, and the bundle must be able to read the file:
 *
 * - The path is not empty, and it does not start with `/`.
 * - No name of the path is empty, `.` or `..`, and the path has no `\`.
 * - The file is a module (`.rego`), a data file (`data.json`), an example input (`examples/<name>.input.json`) or the
 *   description of an example input (`examples/<name>.md`).
 * - No file of the [files] has the path.
 */
@Rego4kVolatile fun pathError(path: String, files: List<SourceFile>): String? {
    val file = SourceFile(path, "")
    return when {
        path.isEmpty() -> "Give the path of the file, for example lib/policy.rego."
        path.startsWith("/") -> "The path $path starts with /. Give a path inside the bundle, for example lib/policy.rego."
        '\\' in path || path.split('/').any { it in OUTSIDE } -> "The path $path is not inside the bundle. A name in a path cannot be empty, . or .."
        !path.endsWith(".rego") && file.isModule ->
            "The bundle cannot read $path. Give a module (.rego), a data file (data.json), an example input (examples/<name>.input.json) or its description (examples/<name>.md)."
        files.any { it.name == path } -> "The file $path already exists."
        else -> null
    }
}

/**
 * A new file at the [path], with the text of an empty file of its kind: `{}` for a data file and an example input, no
 * text for a description, and a package for a module. The package is the directory of the path, or the name of the file at the root. A part that
 * is not a Rego var changes into one, so `my-lib/new.rego` gets `package my_lib`.
 */
@Rego4kVolatile fun newFile(path: String): SourceFile {
    val file = SourceFile(path, "")
    if (file.isExampleDescription) return file
    if (!file.isModule) return file.copy(text = "{}")
    val parts = path.split('/').dropLast(1).ifEmpty { listOf(path.substringAfterLast('/').removeSuffix(".rego")) }
    return file.copy(text = "package ${parts.joinToString(".", transform = ::regoVar)}\n")
}

/** The [part] of a path as a Rego var: each character that a var cannot have becomes `_`, and a `p` comes before a digit. */
private fun regoVar(part: String): String = part.replace(Regex("[^A-Za-z0-9_]"), "_").let { if (it.isEmpty() || it.first().isDigit()) "p$it" else it }

/** The names that make a path go outside the bundle, or that make it ambiguous. */
private val OUTSIDE = setOf("", ".", "..")
