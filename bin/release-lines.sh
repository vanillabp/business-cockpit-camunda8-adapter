#!/usr/bin/env bash
#
# Which release lines does a release publish? Every line-<line> profile of the POM, except the
# preview line. A preview line is built against a pre-release of the next Camunda minor. It gets
# its snapshot like every other line, and nothing more, so a release never puts a line built on an
# alpha of Camunda on Maven Central. The line goes into a release once Camunda releases that minor
# and its profile no longer sets camunda8.line.preview. See
# DECISIONS.pending/preview-line-never-released.md.
#
# Which line is the preview line is asked of bin/line-preview.sh of the Camunda 8 adapter and of
# nothing else. The release and the line matrix both call this script, so they cannot answer the
# question differently. The workflows check the adapter out to get that script.
#
# Prints the lines to release as a JSON array, for example ["8.8","8.9","8.10"], and says on
# stderr which line it left out and why. Exit code 2 and a sentence on stderr mean it cannot
# tell. A release then stops, because a line it cannot judge may be the preview line.
#
# Usage:  bin/release-lines.sh <line-preview.sh of the Camunda 8 adapter> [pom]
#
# The job 'release-lines' of .github/workflows/build.yaml holds it against a POM with a preview
# line in it.
#
set -euo pipefail

if [ $# -lt 1 ] || [ $# -gt 2 ]; then
  echo "Usage: $(basename "$0") <line-preview.sh of the Camunda 8 adapter> [pom]" >&2
  exit 2
fi

line_preview="$1"
pom="${2:-$(dirname "$0")/../pom.xml}"

if [ ! -x "$line_preview" ]; then
  echo "There is no runnable ${line_preview}, so nothing says which line is the preview line." >&2
  exit 2
fi
if [ ! -f "$pom" ]; then
  echo "There is no ${pom}, so nothing says which lines a release publishes." >&2
  exit 2
fi

lines="$(sed -n 's|.*<id>line-\([0-9][^<]*\)</id>.*|\1|p' "$pom")"
if [ -z "$lines" ]; then
  echo "${pom} has no line-* profile, so a release would publish nothing." >&2
  exit 2
fi

released=()
for line in $lines; do
  # line-preview.sh exits with 2 when it cannot tell, and 'set -e' ends this script with it
  preview="$("$line_preview" "$line" "$pom")"
  if [ "$preview" = "true" ]; then
    echo "Line ${line} is the preview line, so a release leaves it out. It gets only its" >&2
    echo "snapshot, like every line." >&2
    continue
  fi
  released+=("$line")
done

if [ "${#released[@]}" -eq 0 ]; then
  echo "Every line of ${pom} is a preview line, so a release would publish nothing." >&2
  exit 2
fi

printf '%s\n' "${released[@]}" | jq -R -s -c 'split("\n")[:-1]'
