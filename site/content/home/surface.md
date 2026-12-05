A **CVE** in any of the **84 Go modules** of OPA's binary will trigger an alert in your supply chain scanning. Because 
OPA is a single binary, it's not possible to swap out a single dependency. This quickly gets tedious in a highly regulated
or security-conscious environment.

OPA v0.47.2 was a release only to update `golang.org/x/net` for CVE-2022-41717.

The binary also compiles in the **Go standard library**, which has had more than 100 CVEs since 2022. Each one flags
every `opa` binary built with an affected Go version, until OPA releases a new build. OPA has also published five
security advisories of its own, two of them in 2026.

The **Kotlin standard library** has about four CVEs in its whole history, the last in 2022, and none affects a current
version. Your JVM application already ships a JDK and, if it is written in Kotlin, the Kotlin standard library. So
rego4k adds no second runtime for your scanner to check.

[`rego4k-core`](/docs/modules/#rego4k-core) depends only on **[parser4k](https://github.com/fork-handles/forkhandles/tree/trunk/parser4k) and
[tuples4k](https://github.com/fork-handles/forkhandles/tree/trunk/tuples4k)**, beside the Kotlin standard
library. They have no recorded CVEs, we have run a security review on both codebases, and they amount to about 1,000
lines of code between them.

Any rego4k module that needs an external library, such as YAML or RE2, is a module that you **choose** to add.

We choose http4k as a primary integration partly because of its [record on security](https://www.http4k.org/security/). 