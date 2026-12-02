package rego4k.server.contracts

import rego4k.server.TestServers

/** OPA's contract, against rego4k in this process, with the bundle of the tests. */
class Rego4kContractTest : OpaContract() {
    override val server = TestServers.server()
}
