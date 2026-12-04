package rego4k.examples.debugger

import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.head
import kotlinx.html.li
import kotlinx.html.link
import kotlinx.html.main
import kotlinx.html.nav
import kotlinx.html.ol
import kotlinx.html.title
import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.then
import org.http4k.routing.bind
import org.http4k.routing.routes
import rego4k.Rego
import rego4k.debugger.catalogs.BundleCatalog
import rego4k.debugger.catalogs.CatalogBundle
import rego4k.debugger.components.PageFrame
import rego4k.debugger.server.Debugger
import rego4k.debugger.signals.SourceFile
import rego4k.server.mounts.Mount

/**
 * The admin pages of an application, with the debugger on the page `/admin/policies/debug/`, behind [adminLogin]. The
 * catalog of the debugger has one bundle, `authz`, with the policy [authzPolicy] and an example input.
 */
fun adminPages(rego: Rego, authzPolicy: String, adminLogin: Filter, adminHome: HttpHandler): HttpHandler {
    // example debugger-host
    val catalog = object : BundleCatalog {
        override fun bundles() =
            listOf(CatalogBundle("authz", revision = "42", hash = "6c1f"))
        override fun files(name: String) =
            if (name != "authz") null else listOf(
                SourceFile("authz/policy.rego", authzPolicy),
                SourceFile(
                    "authz/examples/viewer-reads.input.json",
                    """{"method": "GET", "user": {"roles": ["viewer"]}}""",
                ),
            )
    }

    val frame = PageFrame { debugger ->
        head {
            title("Admin: policies")
            link(rel = "stylesheet", href = "/assets/admin.css")
            debugger.head(this)
        }
        body {
            nav { a("/admin") { +"Admin" }; a("/admin/policies") { +"Policies" } }
            ol("breadcrumbs") { li { a("/admin") { +"Admin" } }; li { +"Debug" } }
            main { debugger.content(this) }
        }
    }

    val debugger = Debugger(rego, catalog = catalog, frame = frame)
    val application = routes(
        "/admin" bind GET to adminHome,
        adminLogin.then(Mount("/admin/policies/debug", debugger).route),
    )
    // example end
    return application
}
