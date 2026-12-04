package rego4k.demo.limits

import io.github.resilience4j.bulkhead.Bulkhead
import io.github.resilience4j.bulkhead.BulkheadConfig
import org.http4k.core.Filter
import org.http4k.core.Response
import org.http4k.core.Status.Companion.SERVICE_UNAVAILABLE
import org.http4k.core.then
import org.http4k.filter.ResilienceFilters
import rego4k.budgets.Budget
import rego4k.caches.RegoCache
import rego4k.debugger.signals.EditorLimits
import rego4k.demo.filters.ClientAddress
import rego4k.demo.filters.ClientRateLimit
import rego4k.demo.filters.SecurityHeaders
import rego4k.server.filters.RequestSizeLimit
import java.time.Duration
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

    /** The most bytes in the body of a request. */
    const val MAX_BODY = 256 * 1024

    /** The most files of the debugger, and the most characters in one file, the input or the query. */
    val EDITOR = EditorLimits(files = 100, fileSize = 64 * 1024)

    /** The requests of one client in each [PERIOD]. */
    const val REQUESTS = 300

    /** The period of the limit of the requests of each client. */
    val PERIOD: Duration = Duration.ofSeconds(10)

    /** The most requests that the demo handles at the same time. */
    const val CONCURRENT = 4

    /** The time that a request waits for a place, if [CONCURRENT] requests run. */
    val WAIT: Duration = Duration.ofSeconds(2)

    /**
     * The filters of the limits of each request, in this order:
     * 1. [SecurityHeaders], so that each response has the headers, also a rejection.
     * 2. [ClientRateLimit] for each address that [clients] gives: 429 above [REQUESTS] in [PERIOD].
     * 3. [RequestSizeLimit]: 413 above [MAX_BODY].
     * 4. http4k's `ResilienceFilters.Bulkheading`: at most [CONCURRENT] requests at the same time. A request that waits
     *    more than [WAIT] gets 503 with `Retry-After`.
     */
    fun filter(clients: ClientAddress): Filter = SecurityHeaders
        .then(ClientRateLimit(clients, REQUESTS, PERIOD))
        .then(RequestSizeLimit(MAX_BODY))
        .then(ResilienceFilters.Bulkheading(Bulkhead.of("demo", BulkheadConfig.custom().maxConcurrentCalls(CONCURRENT).maxWaitDuration(WAIT).build())) {
            Response(SERVICE_UNAVAILABLE).header("Retry-After", "1").body("The demo is busy. Try again in 1 s.")
        })
}
