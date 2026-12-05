package rego4k.examples.home

import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.head
import kotlinx.html.main
import kotlinx.html.nav
import kotlinx.html.title
import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.NoOp
import org.http4k.core.then
import org.http4k.routing.bind
import org.http4k.routing.routes
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.caches.RegoCache
import rego4k.debugger.catalogs.BundleCatalog
import rego4k.debugger.catalogs.CatalogBundle
import rego4k.debugger.components.PageFrame
import rego4k.debugger.server.Debugger
import rego4k.debugger.signals.SourceFile
import rego4k.server.DecisionServer
import rego4k.server.bundles.HostedBundles
import rego4k.server.mounts.Mount
import rego4k.server.opa.OpaApi
import rego4k.stdlib.stdlib
import kotlin.io.path.readText
import rego4k.re2.Re2Engine

/**
 * The admin pages of an application, behind [adminLogin]: its home page [adminHome] at `/admin`, OPA's REST API for
 * the bundle of the home page at `/admin/policies/opa`, and the debugger at `/admin/policies/debug`.
 */
fun adminApplication(adminLogin: Filter, adminHome: HttpHandler): HttpHandler {
    val rego = Rego(Builtins.Pure.stdlib(Re2Engine), cache = RegoCache())
    val bundles = HostedBundles(rego, { Bundle.read(homeBundle) })
    val myCatalog = object : BundleCatalog {
        override fun bundles() = listOf(CatalogBundle("authz", null, "6c1f"))
        override fun files(name: String) =
            if (name == "authz") listOf(SourceFile("authz/policy.rego", homeBundle.resolve("authz/policy.rego").readText())) else null
    }
    val adminFrame = PageFrame { debugger ->
        head { title("Admin: policies"); debugger.head(this) }
        body {
            nav { a("/admin") { +"Admin" } }
            main { debugger.content(this) }
        }
    }
    // example home-http4k
    val opa = DecisionServer(
        Filter.NoOp,
        listOf(OpaApi.module(bundles)),
    )
    // your navigation around it
    val debugger = Debugger(
        rego,
        catalog = myCatalog,
        frame = adminFrame,
    )
    val application = adminLogin.then(
        routes(
            "/admin" bind GET to adminHome,
            Mount("/admin/policies/opa", opa).route,
            Mount("/admin/policies/debug", debugger).route,
        ),
    )
    // example end
    return application
}
