#!/bin/sh
# Turns Trivy JSON reports of the pinned and the candidate eclipse-temurin images into a Markdown summary for the
# weekly bump pull request (.github/workflows/temurin-digest.yml). Requires jq.
#
# Usage: sh temurin-trivy-report.sh <current.json> <current image> <candidate.json> <candidate image>
#
# Writes the Markdown to stdout. Each finding is marked with whether the candidate image still has it.
set -e
CURRENT_JSON=$1
CURRENT_IMAGE=$2
CANDIDATE_JSON=$3
CANDIDATE_IMAGE=$4
MAX_ROWS=${MAX_ROWS:-150}

[ -f "$CURRENT_JSON" ] && [ -f "$CANDIDATE_JSON" ] || { echo "usage: $0 current.json image candidate.json image" >&2; exit 1; }

# one line per (vulnerability, package), most severe first
findings() {
  jq -c '[.Results[]? | .Target as $target | .Vulnerabilities[]?
      | {id: .VulnerabilityID, pkg: .PkgName, installed: .InstalledVersion, fixed: (.FixedVersion // ""),
         severity: .Severity, title: ((.Title // "") | gsub("[|\n\r]"; " ")), target: $target}]
    | unique_by([.id, .pkg])
    | sort_by((if .severity == "CRITICAL" then 0 else 1 end), .id)' "$1"
}

CURRENT=$(findings "$CURRENT_JSON")
CANDIDATE=$(findings "$CANDIDATE_JSON")

count() {
  echo "$1" | jq --arg s "$2" '[.[] | select(.severity == $s)] | length'
}

echo "### Trivy scan of the pinned image"
echo
echo "\`$CURRENT_IMAGE\`: **$(count "$CURRENT" CRITICAL) CRITICAL, $(count "$CURRENT" HIGH) HIGH**"
echo
echo "### Candidate image"
echo
echo "\`$CANDIDATE_IMAGE\`: **$(count "$CANDIDATE" CRITICAL) CRITICAL, $(count "$CANDIDATE" HIGH) HIGH**"
echo
echo "$CURRENT" | jq -r --argjson candidate "$CANDIDATE" '
  ($candidate | map([.id, .pkg]) ) as $remaining
  | [.[] | select(([.id, .pkg]) as $k | $remaining | index([$k]) | not)] | length
  | "The candidate fixes \(.) of the findings in the pinned image."'
echo
echo "| Severity | Vulnerability | Package | Installed | Fixed in | Fixed by candidate | Title |"
echo "|---|---|---|---|---|---|---|"
echo "$CURRENT" | jq -r --argjson candidate "$CANDIDATE" --argjson max "$MAX_ROWS" '
  ($candidate | map([.id, .pkg])) as $remaining
  | .[:$max][]
  | ([.id, .pkg]) as $k
  | "| \(.severity) | [\(.id)](https://avd.aquasec.com/nvd/\(.id | ascii_downcase)) | \(.pkg) | \(.installed) | \(.fixed) | \(if ($remaining | index([$k])) then "no" else "yes" end) | \(.title) |"'

TOTAL=$(echo "$CURRENT" | jq length)
if [ "$TOTAL" -gt "$MAX_ROWS" ]; then
  echo
  echo "Showing $MAX_ROWS of $TOTAL findings. The full reports are attached to the workflow run."
fi

NEW_IN_CANDIDATE=$(echo "$CANDIDATE" | jq -r --argjson current "$CURRENT" '
  ($current | map([.id, .pkg])) as $before
  | [.[] | select(([.id, .pkg]) as $k | $before | index([$k]) | not) | "\(.severity) \(.id) (\(.pkg))"] | join(", ")')
if [ -n "$NEW_IN_CANDIDATE" ]; then
  echo
  echo "Findings in the candidate image that the pinned image does not have: $NEW_IN_CANDIDATE"
fi
