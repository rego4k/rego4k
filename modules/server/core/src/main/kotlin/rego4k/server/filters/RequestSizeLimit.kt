package rego4k.server.filters

import org.http4k.core.Body
import org.http4k.core.Filter
import org.http4k.core.Response
import org.http4k.core.Status.Companion.REQUEST_ENTITY_TOO_LARGE
import java.nio.ByteBuffer

/**
 * A filter that rejects a request with a body of more than a number of bytes, with the status 413 (Content Too Large).
 * A server that evaluates the documents of other people needs a limit, because the server reads each body into memory.
 *
 * - If the `Content-Length` of the request is more than the limit, the filter rejects the request before it reads the body.
 * - Else, the filter reads at most the limit and one byte of the body, so a request without a `Content-Length`, or
 *   with a false one, cannot fill the memory. The next handler gets the body that the filter read.
 *
 * http4k 6.61 has no filter for the size of a request, and its `SizeLimitedInputStream` is internal. Thus
 * rego4k has this small filter.
 *
 * ```
 * val server = RequestSizeLimit(256 * 1024).then(DecisionServer(authentication, modules))
 * ```
 */
object RequestSizeLimit {
    operator fun invoke(maxBytes: Int): Filter = Filter { next ->
        { request ->
            val declared = request.header("Content-Length")?.toLongOrNull()
            val body = if (declared != null && declared > maxBytes) null else read(request.body, maxBytes)
            if (body == null) tooLarge(maxBytes) else next(request.body(body))
        }
    }

    /** The [body] in memory, or null if it has more than [maxBytes] bytes. */
    private fun read(body: Body, maxBytes: Int): Body? {
        val bytes = body.stream.use { it.readNBytes(maxBytes + 1) }
        return if (bytes.size > maxBytes) null else Body(ByteBuffer.wrap(bytes))
    }

    private fun tooLarge(maxBytes: Int) = Response(REQUEST_ENTITY_TOO_LARGE).body("The body of the request has more than $maxBytes bytes.")
}
