A **CVE** in any of the **84 Go modules** of OPA's binary is an alert in your image. OPA v0.47.2 was a release only to update `golang.org/x/net` for CVE-2022-41717.

[`rego4k-core`](/docs/modules/#rego4k-core) depends only on **parser4k and tuples4k**, beside the Kotlin standard library. A module that needs an external library, such as YAML or RE2, is a module that you **choose** to add.

**Replace it:** give `Rego` only the `Builtins` that you need. The default engine has no builtins.
