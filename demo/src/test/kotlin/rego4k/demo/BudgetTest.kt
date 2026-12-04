package rego4k.demo

import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.INTERNAL_SERVER_ERROR
import org.http4k.webdriver.datastar.DatastarWebDriver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openqa.selenium.By
import rego4k.budgets.Budget
import java.net.URI
import java.net.URLEncoder

/** Each evaluation of the demo has a budget, and each page shows the error of an evaluation that uses more. */
class BudgetTest {
    /** A browser on the [demo]. It resolves a relative URL against the URL of the page, as a browser does. */
    private class Browser(demo: Demo) {
        val driver: DatastarWebDriver = DatastarWebDriver({ request: Request ->
            demo(if (request.uri.path.startsWith("/")) request else request.uri(request.uri.path(URI(driver.currentUrl).resolve(request.uri.path).path)))
        })
    }

    private fun driver(demo: Demo) = Browser(demo).driver

    @Test
    fun `the debugger shows the error of a query that uses more than the budget`() {
        val driver = driver(Demo())
        driver.get("/debugger/?bundle=default&query=" + URLEncoder.encode("count(numbers.range(1, 1000000000))", Charsets.UTF_8))
        driver.findElement(By.id("start")).click()
        driver.findElement(By.id("continue")).click()
        val status = driver.findElement(By.id("status")).text
        assertTrue(status.contains("eval_cancel_error: caller cancelled query execution: the evaluation used more than 100000 steps")) { status }
    }

    @Test
    fun `the page of the decisions shows the error of a decision that uses more than the budget`() {
        val driver = driver(Demo(budget = Budget(steps = 10)))
        driver.get("/policies/default")
        driver.findElement(By.id("decide")).click()
        driver.findElement(By.id("decide")).click()
        val errors = driver.findElements(By.cssSelector("#decision .text-error")).map { it.text }
        assertEquals(2, errors.size, errors.toString())
        assertTrue(errors.all { it.startsWith("eval_cancel_error: caller cancelled query execution: the evaluation used more than 10 steps") }) { errors.toString() }
    }

    @Test
    fun `the query API gives OPA's error of a cancelled query`() {
        val response = Demo()(Request(POST, "/v1/query").body("""{"query": "x := count(numbers.range(1, 1000000000))"}"""))
        assertEquals(INTERNAL_SERVER_ERROR, response.status)
        assertTrue(response.bodyString().contains("eval_cancel_error")) { response.bodyString() }
    }
}
