# The latest release of OPA

Each day, the workflow `opa-latest` tests rego4k against the latest release of OPA, if it is not the pinned version. The workflow writes this page. Do not change it by hand.

The pinned version (`opaVersion` in `gradle.properties`) was OPA v1.23.0 at the time of the last run. [The latest release of OPA](/verification/#the-latest-release-of-opa) describes the checks of the workflow.

## The tested versions

The record is [verification/opa-latest/tested-versions.tsv](verification/opa-latest/tested-versions.tsv). The date is the date of the last run that gave different results. Each column of a check gives the outcome of its step.

| Version | Date | Baseline | Tests | Fuzz gate | Fuzz run | Differences | Not documented | Stale |
|---|---|---|---|---|---|---|---|---|
| v1.23.2 | 2026-12-10 | v1.23.0 | success | success | success | 0 | 0 | 0 |
| v1.23.1 | 2026-12-09 | v1.23.0 | success | success | success | 0 | 0 | 0 |

## The differences of OPA v1.23.2

OPA v1.23.2 has 0 differences from OPA v1.23.0. Differences that are not documented: 0. Documented differences that do not occur: 0. The workflow fails until each difference is fixed or documented, and each documented difference occurs.

For each difference that is not documented, do these steps:
1. Run the command of the difference, with `OPA_BIN` set to the opa binary of the release.
2. Correct rego4k, so that the difference does not occur. Do not break the checks against the pinned version.
3. If the difference must stay, add a line with its key and the reason to [verification/opa-latest/documented-differences.tsv](verification/opa-latest/documented-differences.tsv). If rego4k gives a different result from OPA on purpose, also add it to [Divergences from OPA](/divergences/).

To get the opa binary of the release, run these commands. For a platform other than Linux on amd64, change `linux_amd64`.

```sh
mkdir -p build/opa-v1.23.2 && cd build/opa-v1.23.2
curl -fLO https://github.com/open-policy-agent/opa/releases/download/v1.23.2/opa_linux_amd64_static
curl -fL https://github.com/open-policy-agent/opa/releases/download/v1.23.2/opa_linux_amd64_static.sha256 | sha256sum -c
chmod +x opa_linux_amd64_static && export OPA_BIN=$PWD/opa_linux_amd64_static && cd -
```

No difference occurs with OPA v1.23.2. You can update the pinned version. See [Update the pinned version of OPA](/verification/#update-the-pinned-version-of-opa).

## The fuzz run

The fuzz run (`fuzzNightly`) uses the date as its seed. Thus its differences have no stable key, and they do not fail the workflow. The job log gives their number. Examine them in the artifact `opa-latest` of the run. A difference can also occur with OPA v1.23.0.
