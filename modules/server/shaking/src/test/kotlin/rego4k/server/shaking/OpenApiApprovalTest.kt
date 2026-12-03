package rego4k.server.shaking

import com.oneeyedmen.okeydoke.Approver
import com.oneeyedmen.okeydoke.junit5.ApprovalsExtension
import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import java.io.File

/**
 * The OpenAPI description of the module `TreeShaking` is the approved file next to this test,
 * `OpenApiApprovalTest.description.approved`. The JSON is indented, with the keys of each object in order.
 */
class OpenApiApprovalTest {
    /** The approved file is next to the test. */
    @JvmField
    @RegisterExtension
    val approvals = ApprovalsExtension(File("src/test/kotlin"))

    @Test
    fun description(approver: Approver) {
        val description = ShakingServers.server()(Request(GET, "/openapi.json")).bodyString()
        approver.assertApproved(JsonWriter.pretty(JsonReader.parse(description), "", "  "))
    }
}
