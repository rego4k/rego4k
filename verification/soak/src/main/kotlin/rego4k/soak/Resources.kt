package rego4k.soak

import java.io.File
import java.lang.management.ManagementFactory

/** The resources of the machine that the run records with each round and each batch, and that select the threads of PIT. */
object Resources {
    /**
     * The memory, in bytes, that new processes can use without swap. On Linux, it is `MemAvailable` of `/proc/meminfo`.
     * On another system, it is the free memory that the JVM sees. That value does not include the caches of the
     * system, so it can be too small.
     */
    fun availableMemory(): Long {
        val meminfo = File("/proc/meminfo")
        if (meminfo.isFile) meminfo.readLines().firstOrNull { it.startsWith("MemAvailable:") }?.let { line ->
            return line.split(Regex("\\s+"))[1].toLong() * 1024
        }
        return (ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean).freeMemorySize
    }

    /** The load average of the last minute, or -1 if the system does not give it. */
    fun loadAverage(): Double = ManagementFactory.getOperatingSystemMXBean().systemLoadAverage

    val processors: Int get() = Runtime.getRuntime().availableProcessors()

    /** The [bytes] in GB, with one decimal, for example `6.2`. */
    fun gigabytes(bytes: Long) = "%.1f".format(bytes / GB.toDouble())

    const val GB = 1024L * 1024 * 1024
}
