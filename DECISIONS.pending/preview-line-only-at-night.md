### The preview line is built at night only, and a red one leaves the night green

Decided on 2026-12-27, when the line 8.11 was added as the preview line. The Camunda 8 adapter has
the same rule since its maintainer decided it on 2026-12-21. This entry changes three sentences of
older decisions:

- Decision 14 builds the preview line in every run of the matrix. Now only a run of
  `line-matrix.yaml` on its own builds it: at night, or started by hand. When the checks of a pull
  request call the matrix, the job `discover` leaves the preview line out.
- Decision 16 keeps the input `preview-line-counts` and the output `broken-all`. Both are gone.
- Decisions 44 and 45 say that a red preview line makes the night red, and that somebody then starts
  the matrix again with `preview-line-counts` turned off. A red preview line leaves the run green
  now, so a release needs no second run.

**Why.** A preview line is built against an alpha of the next Camunda minor. An alpha cluster has bugs
which nobody here can fix. A red job of that line on a pull request takes the time of its author, and
a red night takes the time of whoever looks after the builds. The chain check and the release both
read the result of the night, and neither has a use for an alpha.

**Who learns of a break.** `release-lines-issue.yaml` reads the steps of each line and not the result of
its job, so it opens an issue for the preview line although the run is green. The issue carries the
label `preview-line` next to `release-lines`. The workers of `vanillabp/ops` skip an issue with that
label.

**The price.** A change which breaks only the preview line shows up in the next night. Whoever needs
the answer earlier starts `Release lines` by hand on the branch.

**The adapter of the preview line is a SNAPSHOT, and it stands in the profile.** The adapter never
releases its preview line, so there is no released version to name. `release-versions.sh` of
`vanillabp/maven-release-parent` does not read a profile with `camunda8.line.preview`. A SNAPSHOT
anywhere else still stops a release.

**The snapshot.** `publish-snapshots.yaml` publishes the preview line like every line, and its job of
that line carries `continue-on-error`.

Places which rely on this entry:

- `pom.xml`, the profile `line-8.11`
- `.github/workflows/line-matrix.yaml`, the jobs `discover`, `line`, `lines-verified` and `ga-lines`
- `.github/workflows/build.yaml`, the jobs `lines` and `line-pins-verified`
- `.github/workflows/publish-snapshots.yaml`, the jobs `discover` and `snapshot`
- `.github/workflows/release-lines-issue.yaml`, the head comment and the label `preview-line`
- `README.md`, the section "Release lines"

