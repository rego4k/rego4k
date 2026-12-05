package rego4k.soak.batches

import java.io.File

/**
 * The command line of PIT for the [batch], with [threads] minions. PIT writes its report (`mutations.xml` and HTML) to
 * the [directory]. Run the command in the directory of the target. PIT 1.30.2 has no history of its own: with the
 * options of the history, it fails with "no history plugin has been installed" (the plugin is a part of the paid Arcmutate).
 * Thus a batch that a stop ends runs again from its start, and the batches are small.
 *
 * The time limit of a test with a mutant is [TIMEOUT_FACTOR] times its normal time, plus [TIMEOUT_MILLIS]. PIT's
 * defaults are 1.25 times and 4 s, and on a loaded machine a slow test can pass the limit without a fault.
 *
 * PIT runs all its tests one time for their coverage, and each test must pass. With a [focus], it runs only the tests in the
 * packages of the focus and the fuzz gate of its targets. Thus a slow test of another package cannot stop the batch, and
 * a mutant takes seconds, not minutes.
 */
fun pitCommand(java: String, targets: Targets, batch: Batch, threads: Int, directory: File, focus: Focus? = null): List<String> {
    val target = batch.target
    val classpath = File(directory, "classpath.txt").apply { parentFile.mkdirs(); writeText(target.classpath.joinToString("\n") { it.absolutePath }) }
    return listOf(
        java, "-Xmx$PIT_HEAP", "-cp", targets.pit.joinToString(File.pathSeparator), "org.pitest.mutationtest.commandline.MutationCoverageReport",
        "--reportDir", directory.absolutePath,
        "--targetClasses", batch.patterns.joinToString(","),
        "--targetTests", if (focus == null) "rego4k.*" else (focus.code + "rego4k.mutation").joinToString(",") { "$it.*" },
        "--excludedTestClasses", targets.excludedTests.joinToString(","),
        "--sourceDirs", target.sources.joinToString(",") { it.absolutePath },
        "--mutableCodePaths", target.classes.joinToString(",") { it.absolutePath },
        "--classPathFile", classpath.absolutePath,
        "--threads", threads.toString(),
        "--timeoutFactor", TIMEOUT_FACTOR.toString(),
        "--timeoutConst", TIMEOUT_MILLIS.toString(),
        "--jvmArgs", (target.jvmArgs + listOfNotNull(focus?.let { "-Dfuzz.targets=${it.targets}" })).joinToString(","),
        "--outputFormats", "XML,HTML",
        "--timestampedReports=false",
        "--failWhenNoMutations=false",
    )
}

/**
 * The number of minions of PIT for the [available] memory, or 0 if the run must wait for more memory. Each minion needs
 * [BYTES_PER_THREAD]: a JVM with 2 GB of heap and, for core and stdlib-pure, the 2 OPA servers of the fuzz gate. PIT needs
 * [MINIMUM_BYTES] at least: with less memory, a minion died of memory in an earlier run. A third of the [processors]
 * at most, because each minion also runs OPA processes and the threads of the JVM.
 */
fun pitThreads(available: Long, processors: Int): Int =
    if (available < MINIMUM_BYTES) 0 else (available / BYTES_PER_THREAD).toInt().coerceIn(1, maxOf(1, processors / 3))

private const val GB = 1024L * 1024 * 1024
const val MINIMUM_BYTES = 6 * GB
private const val BYTES_PER_THREAD = 3 * GB
private const val PIT_HEAP = "1g"
private const val TIMEOUT_FACTOR = 2.0
private const val TIMEOUT_MILLIS = 30_000
