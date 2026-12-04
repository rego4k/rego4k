# The latest release of OPA

Each day, the workflow `opa-latest` tests rego4k against the latest release of OPA, if it is not the pinned version. The workflow writes this page. Do not change it by hand.

The pinned version (`opaVersion` in `gradle.properties`) is OPA v1.23.0. [The latest release of OPA](/verification/#the-latest-release-of-opa) tells which checks the workflow runs.

## The tested versions

The record is [verification/opa-latest/tested-versions.tsv](verification/opa-latest/tested-versions.tsv). The workflow has not tested a release of OPA after v1.23.0 yet. When it tests one, this page will give each difference of that release from the pinned version, with its key and the command that shows it.
