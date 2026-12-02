// The conventions for each rego4k module: Kotlin on JVM 21, names, JUnit, and the OPA conformance suite
// for tests. The build file of a module only lists its dependencies.

import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import java.util.concurrent.Callable

plugins {
    id("org.jetbrains.kotlin.jvm")
    `java-library`
}

group = "rego4k"
version = "0.1.0-SNAPSHOT"
base.archivesName = "rego4k-${project.name}"
// A module can read its version from the manifest of its jar, for example the provenance of rego4k-server-policies.
tasks.named<Jar>("jar") { manifest { attributes("Implementation-Version" to project.version) } }

kotlin {
    jvmToolchain(21)
    compilerOptions {
        // All warnings, including the extra checks (unused variables, redundant code, ...), stop the build.
        extraWarnings.set(true)
        allWarningsAsErrors.set(true)
    }
}

val libs = versionCatalogs.named("libs")
dependencies {
    testImplementation(platform(libs.findLibrary("junit-bom").get()))
    testImplementation(libs.findLibrary("junit-jupiter").get())
    testRuntimeOnly(libs.findLibrary("junit-platform-launcher").get())
}

// --- OPA conformance suite: the YAML test cases of OPA `opaVersion` (gradle.properties) ---------------
val opaVersion = providers.gradleProperty("opaVersion").get()
val opaTestsDir = layout.buildDirectory.dir("opa-tests/$opaVersion")

val fetchOpaTests = tasks.register("fetchOpaTests") {
    description = "Downloads the OPA YAML conformance test cases for $opaVersion"
    val out = opaTestsDir
    outputs.dir(out)
    doLast {
        val dir = out.get().asFile
        val tarball = File(temporaryDir, "opa.tar.gz")
        uri("https://codeload.github.com/open-policy-agent/opa/tar.gz/refs/tags/$opaVersion")
            .toURL().openStream().use { input -> tarball.outputStream().use { input.copyTo(it) } }
        dir.deleteRecursively(); dir.mkdirs()
        val proc = ProcessBuilder(
            "tar", "-xzf", tarball.absolutePath, "-C", dir.absolutePath,
            "--strip-components=6", "opa-${opaVersion.removePrefix("v")}/v1/test/cases/testdata/v1"
        ).inheritIO().start()
        check(proc.waitFor() == 0) { "failed to extract OPA test cases" }
    }
}

tasks.test {
    useJUnitPlatform()
    // The files next to the tests that the tests read, for example YAML cases and example bundles. They are not Kotlin
    // sources, so Gradle does not see them as inputs unless this line declares them. Without it, a test can stay up to date
    // after one of these files changes.
    inputs.files(fileTree("src/test/kotlin") { exclude("**/*.kt") }).withPropertyName("testFiles")
    // A test can compare the README of the module with the code, for example a diagram of the package dependencies.
    inputs.files(fileTree(".") { include("README.md") }).withPropertyName("readme")
    // Only the modules whose tests read the suite need it. The names of these tests start with `Opa`, for example `OpaConformanceTest`.
    if (!fileTree("src/test/kotlin") { include("**/Opa*Test.kt") }.isEmpty) dependsOn(fetchOpaTests)
    systemProperty("opa.tests.dir", opaTestsDir.get().asFile.absolutePath)
    maxHeapSize = "2g"
    testLogging { events("failed"); exceptionFormat = TestExceptionFormat.SHORT }
}

// --- Unused code ---------------------------------------------------------------------------------
// The compiler does not report unused declarations that are not local. This check (verification/unused-code) does:
// a declaration of this module must have a use somewhere in the build, in main code, tests or the benchmark.
val unusedCode = tasks.register<JavaExec>("unusedCode") {
    group = "verification"
    description = "Fails if a declaration in the main code of this module has no use in the build"
    val tool = project(":unused-code")
    val sourceSetsOf = { p: Project -> p.extensions.findByType<SourceSetContainer>()?.toList().orEmpty() }
    val allClasses = files(Callable { rootProject.subprojects.flatMap { p -> sourceSetsOf(p).map { it.output.classesDirs } } })
    val allClasspaths = files(Callable { rootProject.subprojects.flatMap { p -> sourceSetsOf(p).map { it.runtimeClasspath } } })
    val checked = sourceSets.main.get().output.classesDirs
    classpath = files(Callable { tool.extensions.getByType<SourceSetContainer>()["main"].runtimeClasspath })
    mainClass.set("rego4k.unused.UnusedCodeKt")
    inputs.files(checked, allClasses)
    argumentProviders.add(CommandLineArgumentProvider { listOf(checked.asPath, allClasses.asPath, allClasspaths.asPath) })
}
tasks.check { dependsOn(unusedCode) }

// --- Package size --------------------------------------------------------------------------------
// A package with many files hides its concepts. This check fails if a package has more than 7 Kotlin files,
// unless `large-packages.txt` in the root allows it. It counts the main and the test sources separately.
val maxPackageFiles = 7
val packageSize = tasks.register("packageSize") {
    group = "verification"
    description = "Fails if a package has more than $maxPackageFiles Kotlin files, unless large-packages.txt allows it"
    val sourceRoots = file("src").listFiles().orEmpty().map { it.resolve("kotlin") }.filter { it.isDirectory }
    val allowList = rootProject.file("large-packages.txt")
    inputs.files(sourceRoots)
    inputs.file(allowList)
    doLast {
        val allowed = allowList.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.associate { line ->
            val reason = line.substringAfter(':', "").trim()
            check(reason.isNotEmpty()) { "large-packages.txt: give the reason after a colon: $line" }
            line.substringBefore(':').trim() to reason
        }
        val tooLarge = sourceRoots.flatMap { root ->
            root.walkTopDown().filter { it.isDirectory }.map { dir ->
                val files = dir.listFiles().orEmpty().count { it.extension == "kt" }
                Triple(dir.relativeTo(root).invariantSeparatorsPath.replace('/', '.'), root.parentFile.name, files)
            }.filter { (pkg, _, files) -> files > maxPackageFiles && pkg !in allowed }.toList()
        }
        if (tooLarge.isNotEmpty()) throw GradleException(
            tooLarge.joinToString("\n") { (pkg, set, files) -> "Package $pkg (src/$set) has $files Kotlin files. The maximum is $maxPackageFiles." } + """

            Divide the package into packages for its concepts. See "A structure that shows the domain" in AGENTS.md.

            Only if each file is an example of the same kind of thing, add the package to large-packages.txt in the root,
            with the reason after a colon. For example, each file of rego4k.values is one kind of Value:
                rego4k.values: one file for each kind of Value.
            Do not add a package that holds different concepts. Divide it.
            """.trimIndent(),
        )
    }
}
tasks.check { dependsOn(packageSize) }

// --- READMEs ---------------------------------------------------------------------------------------
// A reader must find the bounded context of a module before they read its code. This check fails if the directory of
// the module, or a directory between it and the root, has no README.md. Below the directory of the module, the
// packages and the KDoc explain the code.
val readmes = tasks.register("readmes") {
    group = "verification"
    description = "Fails if the directory of the module, or a directory above it, has no README.md"
    val dirs = generateSequence(projectDir) { it.parentFile }.takeWhile { it != rootDir }.toList()
    inputs.files(dirs.map { it.resolve("README.md") }.filter { it.isFile })
    doLast {
        val missing = dirs.filter { !it.resolve("README.md").isFile }.map { it.relativeTo(rootDir).invariantSeparatorsPath }
        if (missing.isNotEmpty()) throw GradleException(
            missing.joinToString("\n") { "$it has no README.md." } + """

            Add a README.md that explains the bounded context of the directory: the problem that it solves, the concepts
            that it holds, and why it is separate from the directories next to it.
            """.trimIndent(),
        )
    }
}
tasks.check { dependsOn(readmes) }

// --- The tree of packages ---------------------------------------------------------------------------
// packages/README.md shows a tree of the main packages of each module in `packages`. This check fails if the tree of
// this module does not name exactly the packages of its main source set, or if a tree is for a directory that is not a
// module. The line before each tree is the link to the README of its module, for example [`core`](core/README.md).
// In a tree, a name below a parent continues the name of the parent: `ast` below `rego4k` is `rego4k.ast`.

val packageTreeReadme = "packages/README.md"

/** The full name of each package in each tree of [packageTreeReadme], by the path of the module below `packages`. */
fun packageTrees(): Map<String, Set<String>> {
    val lines = rootDir.resolve(packageTreeReadme).readLines()
    val moduleLink = Regex("""^\[`([\w/-]+)`]\(\1/README\.md\)""")
    val treeLine = Regex("""^((?:[│ ] {3}|[├└]── )*)([\w.]+)""")
    return lines.indices.filter { lines[it] == "```text" }.associate { start ->
        val module = moduleLink.find(lines.getOrElse(start - 1) { "" })?.groupValues?.get(1)
            ?: throw GradleException("$packageTreeReadme:$start: put the link to the README of the module on the line before the tree.")
        val path = mutableListOf<String>() // the full names from the root of the tree to the last line
        val packages = lines.drop(start + 1).takeWhile { it != "```" }.mapIndexed { i, line ->
            val (prefix, name) = treeLine.find(line)?.destructured
                ?: throw GradleException("$packageTreeReadme:${start + 2 + i}: a line of a tree must start with a package name.")
            val depth = prefix.length / 4
            if (depth > path.size) throw GradleException("$packageTreeReadme:${start + 2 + i}: the line is too far to the right.")
            path.subList(depth, path.size).clear()
            path.add(if (depth == 0) name else "${path.last()}.$name")
            path.last()
        }
        module to packages.toSet()
    }
}

val packagesDir = rootDir.resolve("packages")
if (projectDir.startsWith(packagesDir)) {
    val packageTree = tasks.register("packageTree") {
        group = "verification"
        description = "Fails if the tree of this module in packages/README.md does not name exactly its main packages"
        val sourceRoot = file("src/main/kotlin")
        val module = projectDir.relativeTo(packagesDir).invariantSeparatorsPath
        inputs.file(rootDir.resolve(packageTreeReadme))
        inputs.files(sourceRoot)
        doLast {
            val trees = packageTrees()
            val packages = sourceRoot.walkTopDown().filter { dir -> dir.listFiles().orEmpty().any { it.extension == "kt" } }
                .map { it.relativeTo(sourceRoot).invariantSeparatorsPath.replace('/', '.') }.toSet()
            val tree = trees[module].orEmpty()
            val errors = trees.keys.filter { !packagesDir.resolve("$it/build.gradle.kts").isFile }
                .map { "$packageTreeReadme has a tree for $it, but packages/$it is not a module. Remove the tree." } +
                (if (module !in trees) listOf("$packageTreeReadme has no tree for the module $module. Add the link to its README, and a tree below it.") else emptyList()) +
                (packages - tree).sorted().map { "The tree of $module in $packageTreeReadme has no line for the package $it. Add a line that tells what it holds." } +
                (tree - packages).sorted().map { "The tree of $module in $packageTreeReadme names $it, but $module has no such package. Remove the line, or correct the name." }
            if (errors.isNotEmpty()) throw GradleException(errors.joinToString("\n"))
        }
    }
    tasks.check { dependsOn(packageTree) }
}

// --- Unused imports -------------------------------------------------------------------------------
// An unused import is not in the bytecode, so the unused-code check cannot see it. It can hide a dependency that the
// package rules forbid, because ArchUnit also reads bytecode. This check reads the source: an import is used if its
// name occurs in the file outside the import and package lines. A star import always counts as used. Kotlin calls
// some functions without their name: `getValue`, `setValue` and `provideDelegate` for `by`, `componentN` for a
// destructuring declaration, and `plus`, `minus`, `times`, `div` and `rem` for the operators `+`, `-`, `*`, `/` and
// `%`. An import of one of these names also counts as used. A declaration with the same name,
// for example `operator fun invoke` in the file, is not a use of the import.
val operatorNames = setOf("getValue", "setValue", "provideDelegate", "plus", "minus", "times", "div", "rem") + (1..9).map { "component$it" }
val unusedImports = tasks.register("unusedImports") {
    group = "verification"
    description = "Fails if a Kotlin file has an import that it does not use"
    val sources = fileTree("src") { include("*/kotlin/**/*.kt") }
    inputs.files(sources)
    doLast {
        val importLine = Regex("""^import\s+([\w.`]+)\s*$""")
        val unused = sources.files.sorted().flatMap { file ->
            val lines = file.readLines()
            val code = lines.filterNot { it.startsWith("import ") || it.startsWith("package ") }.joinToString("\n")
            lines.mapNotNull { importLine.matchEntire(it)?.groupValues?.get(1) }
                .filter { name -> !name.endsWith(".*") }
                .map { it.substringAfterLast('.').trim('`') }
                .filter { name ->
                    val declaration = Regex("""\b(fun|val|var|class|object)\s+(<[^>]*>\s*)?([\w.<>?, ]+\.)?${Regex.escape(name)}\b(?!\s*\.)""")
                    name !in operatorNames && !Regex("""(?<![\w$])${Regex.escape(name)}\b""").containsMatchIn(code.replace(declaration, ""))
                }
                .map { "${file.relativeTo(projectDir)}: import of $it" }
        }
        if (unused.isNotEmpty()) throw GradleException(unused.joinToString("\n") + "\n\nRemove each import that the file does not use.")
    }
}
tasks.check { dependsOn(unusedImports) }

// --- Debug helpers, for modules whose tests define them -------------------------------------------
fun testMain(name: String, mainClass: String, source: String, description: String, args: () -> List<String>) {
    if (!file("src/test/kotlin/$source").exists()) return
    tasks.register<JavaExec>(name) {
        this.description = description
        dependsOn("testClasses", fetchOpaTests)
        classpath = sourceSets.test.get().runtimeClasspath
        this.mainClass.set(mainClass)
        args(args())
    }
}
testMain("opaCase", "rego4k.OpaCaseKt", "rego4k/OpaCase.kt",
    "Prints the compiled rules and the result of one conformance case. Example: -Pnote='aggregates/count'") {
    listOf(opaTestsDir.get().asFile.absolutePath, (findProperty("note") ?: "").toString())
}
testMain("regoEval", "rego4k.RegoEvalKt", "rego4k/RegoEval.kt", "Evaluates a query and prints the bindings. Example: -Pq='1 + 1'") {
    listOf((findProperty("q") ?: "").toString())
}
