package rego4k.fuzz.records

import com.sun.management.OperatingSystemMXBean
import java.io.File
import java.lang.management.ManagementFactory

/** The resources of the machine. A run records them, and they limit its processes. */
object Machine {
    private val system = ManagementFactory.getOperatingSystemMXBean() as OperatingSystemMXBean

    val processors: Int get() = Runtime.getRuntime().availableProcessors()

    /** The memory of the machine, in bytes. */
    fun totalMemory(): Long = system.totalMemorySize

    /**
     * The memory, in bytes, that new processes can use without swap. On Linux, it is `MemAvailable` of `/proc/meminfo`.
     * On another system, it is the free memory that the JVM sees. That value does not include the caches of the
     * system, so it can be too small.
     */
    fun availableMemory(): Long {
        val line = File("/proc/meminfo").takeIf { it.isFile }?.readLines()?.firstOrNull { it.startsWith("MemAvailable:") }
        return if (line == null) system.freeMemorySize else line.split(Regex("\\s+"))[1].toLong() * 1024
    }

    /** The load average of the last minute, or -1 if the system does not give it. */
    fun loadAverage(): Double = system.systemLoadAverage

    /** The [bytes] in GB, with one decimal, for example `6.2`. */
    fun gigabytes(bytes: Long) = "%.1f".format(bytes / GB.toDouble())

    const val GB = 1024L * 1024 * 1024
}
