package rego4k.gradle.bench

/**
 * A worker of the Interleave driver: a JVM that runs [main] (a class in `rego4k.benchmark.timings`) with [flags].
 * [jdk] is its JDK, [heap] its maximum heap and [jvm] its other JVM flags.
 */
class Worker(
    val name: String,
    val jdk: Jdk,
    val heap: String,
    val main: String,
    val flags: List<String> = emptyList(),
    val jvm: List<String> = emptyList(),
) {
    /** The JDK of a worker. */
    enum class Jdk {
        /** The JDK 21 of the Gradle toolchain. */
        HOTSPOT,

        /** The GraalVM JDK in `.bench-tools` (see [GraalJavaExec]). */
        GRAALVM,
    }
}
