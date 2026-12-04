package rego4k.demo.limits

import rego4k.budgets.Budget
import rego4k.caches.RegoCache
import kotlin.time.Duration.Companion.seconds

/**
 * The limits of the demo on the internet, on one small dyno (512 MB, with a heap of 300 MB). Anyone can send a policy,
 * a query and an input, so one request must not stop the demo. See "Limits" in the README of the demo for the reasons
 * of the numbers.
 */
object DemoLimits {
    /**
     * The budget of each evaluation: the debugger, the decisions, the signed decisions and the REST API. The
     * decision of each example of the built-in bundles uses at most 354 steps (`kubernetes`) and 1 ms.
     */
    val BUDGET = Budget(time = 2.seconds, steps = 100_000)

    /**
     * A new cache of compiled policies, with at most 32 MiB and 200 policies. The debugger compiles the modules of each
     * page, so a cache without a limit grows with each edit.
     */
    fun cache(): RegoCache = RegoCache(maxBytes = 32L * 1024 * 1024, maxEntries = 200)
}
