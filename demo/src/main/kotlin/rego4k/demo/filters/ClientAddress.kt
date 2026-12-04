package rego4k.demo.filters

import org.http4k.core.Request

/**
 * Gives the address of the client of a request, for the limit of requests of each client ([ClientRateLimit]).
 * - [SOCKET] gives the address of the TCP connection. Use it when the clients connect to the demo directly.
 * - [HEROKU] gives the last address of `X-Forwarded-For`. Use it behind the router of Heroku.
 */
fun interface ClientAddress {
    /** The address of the client of [request], or `unknown` if the request has none. */
    fun of(request: Request): String

    companion object {
        /** The address of the TCP connection. */
        val SOCKET = ClientAddress { request -> request.source?.address ?: UNKNOWN }

        /**
         * The address that the router of Heroku adds at the end of `X-Forwarded-For`: the address that connected to the
         * router. A client can send its own `X-Forwarded-For`, and the router keeps it before the address that it adds.
         * Thus only the last address is true. Without the header, it gives the address of the TCP connection.
         */
        val HEROKU = ClientAddress { request ->
            request.headerValues("X-Forwarded-For").lastOrNull()?.substringAfterLast(',')?.trim()?.takeIf { it.isNotEmpty() } ?: SOCKET.of(request)
        }

        private const val UNKNOWN = "unknown"
    }
}
