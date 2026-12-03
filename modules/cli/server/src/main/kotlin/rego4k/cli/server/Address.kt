package rego4k.cli.server

import com.sun.net.httpserver.HttpServer
import org.http4k.core.HttpHandler
import org.http4k.server.HttpExchangeHandler
import rego4k.cli.flags.UsageException
import java.net.InetSocketAddress
import java.util.concurrent.Executors

/**
 * The address that the server listens on, as `opa run --addr` gives it: `<host>:<port>`, for example `localhost:8181`,
 * or `:<port>` for all the interfaces of the host. An IPv6 host has brackets: `[::1]:8181`.
 */
class Address(private val host: String, private val port: Int) {
    /**
     * Starts an HTTP server of the JDK at this address, with the [handler], and gives it. http4k's `SunHttp` listens
     * on all the interfaces, but OPA's default `localhost:8181` listens only on the loopback interface.
     */
    fun serve(handler: HttpHandler): HttpServer {
        val socket = if (host.isEmpty()) InetSocketAddress(port) else InetSocketAddress(host, port)
        return HttpServer.create(socket, 0).apply {
            createContext("/", HttpExchangeHandler(handler))
            executor = Executors.newVirtualThreadPerTaskExecutor()
            start()
        }
    }

    companion object {
        /** OPA's default address. */
        const val DEFAULT = "localhost:8181"

        /** The address of the [text] of `--addr`. If it is not valid, or if it is a UNIX domain socket, this function throws a [UsageException]. */
        fun parse(text: String): Address {
            if (text.startsWith("unix://")) throw UsageException("not supported by rego4k: a UNIX domain socket in --addr")
            val port = text.substringAfterLast(':', "").toIntOrNull()?.takeIf { it in 0..65535 }
                ?: throw UsageException("the value of --addr is [<host>]:<port>: $text")
            return Address(text.substringBeforeLast(':').removePrefix("[").removeSuffix("]"), port)
        }
    }
}
