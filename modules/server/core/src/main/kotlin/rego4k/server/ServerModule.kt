package rego4k.server

import org.http4k.contract.ContractRoute
import org.http4k.core.Filter
import org.http4k.core.NoOp

/**
 * A part of a [DecisionServer], for example OPA's REST API (`OpaApi`), the signed decisions or the debugger. The
 * operator chooses the modules of a server: a module that the server does not get has no routes.
 *
 * - [routes] are routes of the contract of the server. The OpenAPI description of the server has them.
 * - [filter] sees each request before the contract matches it. A module uses it for what a contract route cannot do:
 *   to join the parts of a path into one segment (see `DocumentPaths`), or to serve the requests below a path, for
 *   example the pages of the debugger. A request that the filter does not serve goes to the next module, then to the
 *   contract.
 *
 * The [name] identifies the module, for example `signing`. Two modules of a server cannot have the same name.
 */
class ServerModule @JvmOverloads constructor(val name: String, val routes: List<ContractRoute>, val filter: Filter = Filter.NoOp)
