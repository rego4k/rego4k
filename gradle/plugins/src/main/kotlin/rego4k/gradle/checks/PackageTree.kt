package rego4k.gradle.checks

import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import java.io.File

/**
 * Fails if the tree of the [module] in the [readme] (`packages/README.md`) does not name exactly the packages of its main
 * source set, or if a tree is for a directory that is not a module. The line before each tree is the link to the README
 * of its module, for example [`core`](core/README.md). In a tree, a name below a parent continues the name of the parent:
 * `ast` below `rego4k` is `rego4k.ast`.
 */
@CacheableTask
abstract class PackageTree : KotlinSourceCheck() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val readme: RegularFileProperty

    /** The path of this module below `packages`, for example `bundles/core`. */
    @get:Input
    abstract val module: Property<String>

    /** The paths below `packages` of all the modules in `packages`. */
    @get:Input
    abstract val modules: SetProperty<String>

    init {
        description = "Fails if the tree of this module in packages/README.md does not name exactly its main packages"
    }

    override fun verify() {
        val module = module.get()
        val trees = packageTrees(readme.get().asFile)
        val packages = packages()["main"].orEmpty().keys
        val tree = trees[module].orEmpty()
        val errors = (trees.keys - modules.get()).map { "$README has a tree for $it, but packages/$it is not a module. Remove the tree." } +
            (if (module !in trees) listOf("$README has no tree for the module $module. Add the link to its README, and a tree below it.") else emptyList()) +
            (packages - tree).sorted().map { "The tree of $module in $README has no line for the package $it. Add a line that tells what it holds." } +
            (tree - packages).sorted().map { "The tree of $module in $README names $it, but $module has no such package. Remove the line, or correct the name." }
        if (errors.isNotEmpty()) throw GradleException(errors.joinToString("\n"))
    }
}

/** The path of the README with the trees, below the root directory. */
private const val README = "packages/README.md"

/** The full name of each package in each tree of the [readme], by the path of the module below `packages`. */
private fun packageTrees(readme: File): Map<String, Set<String>> {
    val lines = readme.readLines()
    val moduleLink = Regex("""^\[`([\w/-]+)`]\(\1/README\.md\)""")
    val treeLine = Regex("""^((?:[│ ] {3}|[├└]── )*)([\w.]+)""")
    return lines.indices.filter { lines[it] == "```text" }.associate { start ->
        val module = moduleLink.find(lines.getOrElse(start - 1) { "" })?.groupValues?.get(1)
            ?: throw GradleException("$README:$start: put the link to the README of the module on the line before the tree.")
        val path = mutableListOf<String>() // the full names from the root of the tree to the last line
        val packages = lines.drop(start + 1).takeWhile { it != "```" }.mapIndexed { i, line ->
            val (prefix, name) = treeLine.find(line)?.destructured
                ?: throw GradleException("$README:${start + 2 + i}: a line of a tree must start with a package name.")
            val depth = prefix.length / 4
            if (depth > path.size) throw GradleException("$README:${start + 2 + i}: the line is too far to the right.")
            path.subList(depth, path.size).clear()
            path.add(if (depth == 0) name else "${path.last()}.$name")
            path.last()
        }
        module to packages.toSet()
    }
}
