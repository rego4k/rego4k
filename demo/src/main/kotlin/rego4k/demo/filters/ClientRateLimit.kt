package rego4k.demo.filters

import io.github.resilience4j.ratelimiter.RateLimiterConfig
import io.github.resilience4j.ratelimiter.internal.AtomicRateLimiter
import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Response
import org.http4k.core.Status.Companion.TOO_MANY_REQUESTS
import org.http4k.core.then
import org.http4k.filter.ResilienceFilters
import java.time.Duration

/**
 * Limits the requests of each client to [requests] in each [period]. Each client (see [ClientAddress]) has its own
 * `RateLimiter` of resilience4j, and http4k's `ResilienceFilters.RateLimit` applies it. The limiter is an
 * `AtomicRateLimiter`, which gives the time to the next period. A request above the limit gets the status 429 with
 * `Retry-After`: the seconds until the next period.
 *
 * The filter keeps the limiters in memory, for at most [maxClients] clients. If a new client comes, the filter forgets the
 * client with the earliest request. Thus the memory of the filter has a limit, even if many addresses send requests.
 * The limit is for one process: two processes each give a client the full limit.
 *
 * http4k's `RateLimit` has one limiter for all the clients, so this filter chooses the limiter of each client.
 */
class ClientRateLimit(
    private val clients: ClientAddress,
    requests: Int,
    period: Duration,
    private val maxClients: Int = 10_000,
) : Filter {
    private val config = RateLimiterConfig.custom().limitForPeriod(requests).limitRefreshPeriod(period).timeoutDuration(Duration.ZERO).build()

    /** The limiter of each client, in the order of their last requests. */
    private val limiters = object : LinkedHashMap<String, AtomicRateLimiter>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AtomicRateLimiter>) = size > maxClients
    }

    /** The limiter of the [client]. If the client has none, it makes a new one. */
    private fun limiter(client: String): AtomicRateLimiter = synchronized(limiters) { limiters.getOrPut(client) { AtomicRateLimiter(client, config) } }

    override fun invoke(next: HttpHandler): HttpHandler = { request ->
        val limiter = limiter(clients.of(request))
        ResilienceFilters.RateLimit(limiter) { tooMany(limiter) }.then(next)(request)
    }

    private fun tooMany(limiter: AtomicRateLimiter): Response {
        val seconds = maxOf(1L, (limiter.detailedMetrics.nanosToWait + 999_999_999) / 1_000_000_000)
        return Response(TOO_MANY_REQUESTS).header("Retry-After", seconds.toString()).body("Too many requests. Try again in $seconds s.")
    }
}
