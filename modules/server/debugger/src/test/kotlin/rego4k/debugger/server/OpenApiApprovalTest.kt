package rego4k.debugger.server

import com.oneeyedmen.okeydoke.Approver
import com.oneeyedmen.okeydoke.junit5.ApprovalsExtension
import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.stdlib.stdlib
import java.io.File
import rego4k.re2.Re2Engine

/**
 * The OpenAPI description of the actions of the debugger is the approved file next to this test,
 * `OpenApiApprovalTest.description.approved`. The JSON is indented, with the keys of each object in order.
 */
class OpenApiApprovalTest {
    /** The approved file is next to the test. */
    @JvmField
    @RegisterExtension
    val approvals = ApprovalsExtension(File("src/test/kotlin"))

    @Test
    fun description(approver: Approver) {
        val description = Debugger(Rego(Builtins.stdlib.pure(Re2Engine)))(Request(GET, "/openapi.json")).bodyString()
        approver.assertApproved(JsonWriter.pretty(JsonReader.parse(description), "", "  "))
    }
}
