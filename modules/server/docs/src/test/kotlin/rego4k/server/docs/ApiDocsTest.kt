package rego4k.server.docs

import org.http4k.core.Filter
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.NoOp
import org.http4k.core.Request
import org.http4k.core.Status.Companion.OK
import org.http4k.webdriver.datastar.DatastarWebDriver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.openqa.selenium.By
import rego4k.encodings.JsonReader
import rego4k.server.DecisionServer
import rego4k.server.docs.pages.DOCS_STYLESHEET
import rego4k.server.mounts.Mount
import rego4k.server.styles.Tokens
import rego4k.values.Obj
import rego4k.values.Str

/** The page of the module `docs` shows the descriptions of a server, with a link to the JSON of each description. */
class ApiDocsTest {
    private val server = DecisionServer(
        Filter.NoOp,
        listOf(ApiDocs.module(listOf("/openapi.json", "/inner/openapi.json")), TestModules.inner, TestModules.echo),
    )

    @Test
    fun `each colour, font family and radius of the page comes from a design token, and a host stylesheet changes them`() {
        assertEquals(emptyList<String>(), Tokens.literals(DOCS_STYLESHEET))
        val branded = DecisionServer(Filter.NoOp, listOf(ApiDocs.module(tokens = Tokens(listOf("/brand/tokens.css")))))
        val driver = DatastarWebDriver(branded)
        driver.get("/openapi")
        assertEquals(listOf("/brand/tokens.css"), driver.findElements(By.cssSelector("link[rel=stylesheet]")).map { it.getAttribute("href") })
        val page = branded(Request(GET, "/openapi")).bodyString()
        assertTrue(page.indexOf(Tokens.DEFAULT_CSS) in 0 until page.indexOf("/brand/tokens.css")) { page }
    }

    @Test
    fun `the page is HTML, links to the JSON, and names each path of the description`() {
        val response = server(Request(GET, "/openapi"))
        assertEquals(OK, response.status)
        assertEquals("text/html; charset=utf-8", response.header("Content-Type"))
        val page = response.bodyString()
        assertTrue(page.contains("""<a href="openapi.json">/openapi.json</a>""")) { page }
        assertTrue(page.contains("""<a href="inner/openapi.json">/inner/openapi.json</a>""")) { page }
        val description = JsonReader.parse(server(Request(GET, "/openapi.json")).bodyString()) as Obj
        val paths = (description["paths"] as Obj).keys.map { (it as Str).value }
        assertEquals(listOf("/v1/echo/{path}", "/v1/ping"), paths)
        for (path in paths) assertTrue(page.contains("<code>$path</code>")) { path }
    }

    @Test
    fun `the page lists the operations of each description, with their parameters, bodies and responses`() {
        val driver = DatastarWebDriver(server)
        driver.get("/openapi")
        assertEquals("rego4k API", driver.title)
        assertEquals(
            listOf("POST /v1/echo/{path}", "GET /v1/ping", "POST /api/tree"),
            driver.findElements(By.cssSelector(".operations a")).map { it.text },
        )
        val echo = driver.findElement(By.id("d0-o0"))
        assertEquals(listOf("pretty", "path"), echo.findElements(By.cssSelector("td:first-child")).map { it.text })
        // The example of the request body.
        assertTrue(echo.text.contains(""""user": "alice"""")) { echo.text }
        // The schema `node` refers to itself: the page shows the reference as the name of the schema.
        val tree = driver.findElement(By.id("d1-o0"))
        assertTrue(tree.text.contains("children: array of node")) { tree.text }
    }

    @Test
    fun `below a mount, the page and its links are below the prefix`() {
        val host = Mount("/admin/opa", server).route
        val page = host(Request(GET, "/admin/opa/openapi")).bodyString()
        assertTrue(page.contains("""<a href="openapi.json">/openapi.json</a>""")) { page }
        assertEquals(OK, host(Request(GET, "/admin/opa/openapi.json")).status)
    }

    @Test
    fun `the page has only GET, and the other requests go to the next modules`() {
        assertEquals(OK, server(Request(POST, "/v1/echo/a/b").body("""{"input": 1}""")).status)
        assertTrue(server(Request(POST, "/openapi")).status != OK)
    }

    @Test
    fun `a module after the page cannot give its description to the page`() {
        val late = DecisionServer(Filter.NoOp, listOf(TestModules.inner, ApiDocs.module(listOf("/inner/openapi.json"))))
        val error = assertThrows<IllegalStateException> { late(Request(GET, "/openapi")) }
        assertEquals("the server gave 404 Not Found for the description /inner/openapi.json", error.message)
    }
}
