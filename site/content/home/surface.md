A **CVE** in any of the **84 Go modules** in `opa` will trigger an alert in supply chain scanning.

This creates toil in a highly regulated or security-conscious environment, whether the CVEs represent real security
risks in OPA or not.

The `opa` binary compiles in the **Go standard library**, which has had >100 CVEs since 2022. Each one flags
any `opa` binary built with an affected Go version, until OPA releases a new build.

This isn't a question of whether Kotlin/JVM or Go is more secure. A JVM application has no choice but to respond to CVEs
in the JRE you have chosen. Go and the OPA dependencies are an _additional_ surface for CVEs. 

If you are running Java, Kotlin _is_ an additional dependency. The **Kotlin standard library** has had four CVEs,
the last in 2022, and none affects a current version. You are free to upgrade Kotlin stdlib in your app without waiting 
for rego4k.

[`rego4k-core`](/docs/modules/#rego4k-core) depends only on **[parser4k](https://github.com/fork-handles/forkhandles/tree/trunk/parser4k) and
[tuples4k](https://github.com/fork-handles/forkhandles/tree/trunk/tuples4k)**, beside the Kotlin standard
library. They have no recorded CVEs. We have run an advesarial security review on both codebases, about 1,000
lines of code between them and found no issues.

Any rego4k module that needs an external library, such as YAML or RE2, is a module that you **choose** to add.

We picked http4k as a primary integration partly because of its [record on security](https://www.http4k.org/security/)
and [lack of dependencies](https://github.com/http4k/http4k/blob/master/core/core/build.gradle.kts).

OPA has published five security advisories of its own, two of them in 2026. In the age of AI this is a good track 
record. rego4k has been tested against all recorded issues raised against OPA and multiple waves of adversarial
code review.