package rego4k.provided.go.zoneinfo

import java.io.IOException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import rego4k.optins.Rego4kVolatile

/**
 * The TZif files of the host, in the directories where Go's `time.LoadLocation` looks before it uses the time zone
 * data in OPA's binary: the directory in `ZONEINFO`, then the directories of the platform.
 */
@Rego4kVolatile object ZoneFiles {
    private val zoneinfo: String? = System.getenv("ZONEINFO")?.takeIf { it.isNotEmpty() }
    private val platformDirectories = listOf("/usr/share/zoneinfo", "/usr/share/lib/zoneinfo", "/usr/lib/locale/TZ", "/etc/zoneinfo")

    /** The result of a search for the file of a zone. */
    sealed interface Search {
        /**
         * The [tzif] of the zone. The file can be a link, for example `localtime`. The [target] is the name of the file
         * that it links to, relative to its directory, for example `Etc/UTC`.
         */
        class Found(val tzif: Tzif, val target: String) : Search

        /** No directory has a valid file. The [error] is Go's first error that is not "no such file or directory". */
        class Missing(val error: String?) : Search
    }

    /**
     * Go's `loadLocation` on the files of the host. Go ignores an error in the `ZONEINFO` directory. In the directories
     * of the platform, Go keeps the first error, and gives it if its time zone data also does not have the zone.
     */
    fun search(name: String): Search {
        zoneinfo?.let { directory -> (read(directory, name) as? Search.Found)?.let { return it } }
        var error: String? = null
        for (directory in platformDirectories) {
            when (val search = read(directory, name)) {
                is Search.Found -> return search
                is Search.Missing -> error = error ?: search.error
            }
        }
        return Search.Missing(error)
    }

    /**
     * Go's `loadTzinfoFromDirOrZip` and `LoadLocationFromTZData`. The error of the system call has Go's text, for
     * example "is a directory". Java removes a slash at the end of a path, so this function gives Go's error for it.
     */
    private fun read(directory: String, name: String): Search {
        val path = try { Path.of(directory, name) } catch (e: InvalidPathException) { return Search.Missing("invalid argument") }
        val (bytes, target) = try {
            Files.readAllBytes(path) to Path.of(directory).toRealPath().relativize(path.toRealPath())
        } catch (e: NoSuchFileException) {
            return Search.Missing(null)
        } catch (e: FileSystemException) {
            return Search.Missing(goError(e.reason ?: e.message))
        } catch (e: IOException) {
            return Search.Missing(goError(e.message))
        }
        if (name.endsWith('/')) return Search.Missing("not a directory")
        val tzif = Tzif.parse(bytes) ?: return Search.Missing("malformed time zone information")
        return Search.Found(tzif, target.toString())
    }

    /** Go's text of an error number is the text of the C library with a lower-case first letter. */
    private fun goError(message: String?): String = message.orEmpty().replaceFirstChar { it.lowercaseChar() }
}
