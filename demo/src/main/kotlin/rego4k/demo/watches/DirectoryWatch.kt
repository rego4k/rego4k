package rego4k.demo.watches

import rego4k.demo.catalogs.DemoCatalog
import rego4k.demo.directories.DemoDirectory
import java.nio.file.Path
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * The watch of the [directory] of the bundles. It finds the bundles that another editor changed, and the new bundles,
 * and reloads them in the decision server with the [catalog]. It tells each error to [log]. A bundle that fails keeps
 * its last policy.
 *
 * The watch compares the modification time and the size of each file (see `BundleDirectory.fingerprint`) one time
 * each second. It does not use the `WatchService` of the JDK, because on macOS the JDK has no native `WatchService`:
 * it examines the files each 10 s by default.
 */
class DirectoryWatch(private val directory: DemoDirectory, private val catalog: DemoCatalog, private val log: (String) -> Unit) {
    private var fingerprints = fingerprints()

    /** Reloads each bundle whose files changed since the last check, and hosts each new bundle. */
    @Synchronized
    fun check() {
        try {
            val now = fingerprints()
            for (bundle in directory.bundles()) {
                if (now[bundle.name] != fingerprints[bundle.name]) catalog.reload(bundle)?.let(log)
            }
            fingerprints = now
        } catch (e: Exception) {
            // A file can go away while the watch reads the directory, or a new directory can have a name that is not a
            // bundle name. The next check tries again. An exception would stop the checks of the scheduler.
            log("${directory.root}: ${e.message}")
        }
    }

    /** Starts a [check] each second on the [scheduler]. The application shuts the scheduler down. */
    fun start(scheduler: ScheduledExecutorService) {
        scheduler.scheduleWithFixedDelay(::check, 1, 1, TimeUnit.SECONDS)
    }

    private fun fingerprints(): Map<String, Map<Path, Pair<Long, Long>>> = directory.bundles().associate { it.name to it.fingerprint() }
}
