### A preview line is never released, only published as a snapshot

This entry narrows decision 9 and decision 14. Both say that a preview line is still released,
because its version says alpha. It also narrows decision 16 where that entry speaks of the lines a
release waits for: once there is a preview line again, a release neither waits for it nor
publishes it. From now on a release publishes the GA lines only.

A preview line is a line whose `line-*` profile sets `camunda8.line.preview`. It is built against
the line of the Camunda 8 adapter which pins a pre-release of the next Camunda minor. Such a line
gets its snapshot like every other line, and nothing more. It goes into a release only when Camunda
releases that minor and the property goes away. Until then nothing on Maven Central carries a
pre-release of Camunda, and nobody can take such a version into production by mistake.

**What a release publishes.** `bin/release-lines.sh` reads the `line-*` profiles of the POM and
leaves out every line for which `bin/line-preview.sh` of the Camunda 8 adapter prints `true`. It
says in the log which line it left out and why. The job `discover` of `release.yaml` uses that
list, and so do the check of the versions on Maven Central and every build after it. So a release
train gets no bundle of the preview line either. No input puts the line back, and the train does
not change the list. If the script cannot tell whether a line is the preview line, the release
stops.

**One answer, not two.** The job `discover` of `line-matrix.yaml` asks the same script, and the
preview line it hands to the matrix is the line the script left out. So the line which may break
in the matrix and the line a release leaves out are always the same line. No workflow keeps a list
of lines.

**A red preview line does not stop the release of the GA lines.** That stays as decisions 14 and 44
say. A run of the night is red when the preview line is, and somebody then starts the matrix again
with `preview-line-counts` turned off. Before this rule that run let the preview line through to
Maven Central untested. Now the preview line is not published at all, so it has nothing to prove
there.

**The snapshot of a preview line has no `alpha` in its name.** It is
`<next version>-<line>-SNAPSHOT`, for example `1.0.1-8.11-SNAPSHOT`, like every line.
`publish-snapshots.yaml` publishes every `line-*` profile and needs no change for it. The adapter's
pin for that line says which pre-release of Camunda is inside. The Camunda 8 adapter follows the
same rule for its own lines.

There is no preview line today, so nothing a release does changes until the line of the first 8.11
pre-release is added.

Places which rely on this entry:

- `bin/release-lines.sh`
- `.github/workflows/release.yaml`, the head comment and the jobs `commit-is-green` and `discover`
- `.github/workflows/line-matrix.yaml`, the job `discover`
- `.github/workflows/build.yaml`, the job `release-lines`
- `pom.xml`, the comment of the profile `line-8.10`
- `README.md`, the section "Release lines", the paragraph about what holds up a release, and
  "Version ordering, and why Renovate does not use maven versioning"

