# opa-issues

The triage of OPA's bug reports and security advisories for rego4k. A bug in OPA can also be a bug in rego4k, so each
report that rego4k can have needs a case that tests it. This directory keeps the record of the reports that we have
triaged, and a page of the reports that nobody has triaged yet. It is not a Gradle module.

## The files

- [`triaged.tsv`](triaged.tsv): one line for each triaged report: the id, the status and a note. The comment at the top
  of the file explains the format. The statuses are `fixed`, `tested` and `irrelevant`.
- [`untriaged.md`](untriaged.md): the reports that are not in `triaged.tsv`, with their titles and links, newest first.
  `issues.py` writes it. Do not change it by hand.
- [`issues.py`](issues.py): finds the reports with the GitHub API and writes the page. A bug report is an issue of
  `open-policy-agent/opa` with the type Bug (issue types started in 2024) or the label `bug`.

## Update the page

The job `opa-issues` of the workflow `nightly` runs `issues.py --page-only` each night, and commits `untriaged.md` to
main if it changed. To update the page on your machine, run `just opa-issues`. The script needs a GitHub token in
`$GITHUB_TOKEN` or in `.scratch/github-token`.

## Triage the reports

1. Run `just opa-issues`. Without `--page-only`, the script also writes the text of each untriaged report to
   `build/opa-issues/batches/` (100 reports for each file) and the advisories to `build/opa-issues/advisories.txt`. The
   text has no HTML comments, template headings, images, bot comments or long logs, so an agent can read many reports.
2. For each report, decide if rego4k can have the bug:
   - If it can, add a case with OPA's result to `modules/builtins/stdlib-impure/src/test/kotlin/rego4k/cases/`, with the
     number of the issue in its note. If the case fails, fix rego4k. The status is `fixed` or `tested`.
   - If it cannot, for example because the bug is in OPA's server, a CLI flag that rego4k does not have or Go code,
     the status is `irrelevant`. Write the reason in the note.
3. Add a line to `triaged.tsv` for each report, and run `just opa-issues` again. Commit the cases, the fixes,
   `triaged.tsv` and `untriaged.md` together.

The goal is a page with no untriaged reports. Then each night shows only the new reports.
