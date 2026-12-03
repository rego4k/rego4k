package rego4k.impure.http

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.encodings.JsonWriter
import rego4k.optins.Rego4kVolatile

/** The tests of [Http.errorResult]. */
@OptIn(Rego4kVolatile::class)
class HttpTest {
    @Test
    fun `an error result has the status code 0 and the error`() {
        assertEquals(
            """{"error":{"code":"eval_http_send_network_error","message":"no host"},"status_code":0}""",
            JsonWriter.write(Http.errorResult("eval_http_send_network_error", "no host")).toString(),
        )
    }
}
