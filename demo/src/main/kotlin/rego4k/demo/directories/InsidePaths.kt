package rego4k.demo.directories

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlin.io.path.exists
import kotlin.io.path.isSymbolicLink

/**
 * The file at the [relative] path in this directory, for example `rego/authz/policy.rego`. The path comes from the
 * browser, so this function refuses each path that can name a file outside the directory, with a [DirectoryException]:
 * - an empty path, an absolute path, or a path with `\`;
 * - a path with an empty name, `.` or `..`, for example `rego/../../x`;
 * - a path through a symbolic link, or to a symbolic link, because a link can point outside the directory.
 */
fun Path.inside(relative: String): Path {
    val names = relative.split('/')
    if (relative.isEmpty() || '\\' in relative || names.any { it.isEmpty() || it == "." || it == ".." }) {
        throw DirectoryException("$relative is not a path inside the bundle")
    }
    var path = this
    for (name in names) {
        path = path.resolve(name)
        if (path.isSymbolicLink()) throw DirectoryException("$relative goes through the symbolic link $path, which can point outside the bundle")
    }
    // A name such as `C:x` on Windows can still give a path outside the directory. The check of the start refuses it.
    if (!path.normalize().startsWith(normalize())) throw DirectoryException("$relative is not a path inside the bundle")
    return path
}

/**
 * Writes the [text] to this file: first to a new file in the same directory, then a rename replaces this file. Thus a
 * reader, for example the watch of the demo or another editor, never reads a file that is half written. The function
 * makes the directories of the file if they do not exist.
 */
fun Path.writeAtomically(text: String) {
    Files.createDirectories(parent)
    val temporary = Files.createTempFile(parent, ".$fileName.", ".tmp")
    try {
        Files.writeString(temporary, text)
        Files.move(temporary, this, ATOMIC_MOVE, REPLACE_EXISTING)
    } finally {
        if (temporary.exists()) Files.delete(temporary)
    }
}
