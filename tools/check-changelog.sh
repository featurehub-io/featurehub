#!/bin/sh
# Fails unless the change adds a changelog entry (a new file in changelog/, see changelog/README.md).
#
#   tools/check-changelog.sh <base-ref> [head-ref] [branch-name]
#
# base-ref is what the change will be merged into (e.g. origin/main), head-ref the change (default HEAD). The entry
# must be *added* by the change: editing one that already exists (from another pull request) does not count.
# Branches named release/* or dependabot/* are exempt.
set -eu

base=${1:?usage: check-changelog.sh <base-ref> [head-ref] [branch-name]}
head=${2:-HEAD}
branch=${3:-}

case "$branch" in
  release/*|dependabot/*) echo "changelog: branch '$branch' is exempt"; exit 0 ;;
esac

types="breaking security feature improvement bugfix docs none"

# readme.md, in any case, is not an entry: release_ready.py skips it the same way
added=$(git diff --diff-filter=A --name-only "$base...$head" -- changelog/ | grep -E '^changelog/[^/]+\.md$' | grep -viE '^changelog/readme\.md$' || true)

if [ -z "$added" ]; then
  echo "changelog: this change does not add an entry. Add a file such as changelog/my-change.md - see changelog/README.md" >&2
  exit 1
fi

bad=0
# one name per line, so a name with spaces stays whole
while IFS= read -r f; do
  content=$(git show "$head:$f")
  # front matter: line 1 is ---, a 'type:' line, then a closing --- ; and some text after it
  # exactly one type: line is allowed (release_ready.py insists on the same); two give 'duplicate', which fails
  type=$(printf '%s\n' "$content" | awk 'NR==1 && $0!="---" {exit} NR>1 && $0=="---" {exit} NR>1 && /^type:/ {n++; sub(/^type:[ \t]*/, ""); sub(/[ \t]+$/, ""); t=$0} END {if (n>1) print "duplicate"; else if (n==1) print t}')
  ok=0
  for t in $types; do [ "$type" = "$t" ] && ok=1; done
  if [ "$ok" -ne 1 ]; then
    echo "changelog: $f needs front matter with exactly one 'type:' line, one of: $types" >&2
    bad=1
    continue
  fi
  body=$(printf '%s\n' "$content" | awk 'NR==1 {next} !done && $0=="---" {done=1; next} done {print}' | tr -d '[:space:]')
  if [ -z "$body" ]; then
    echo "changelog: $f has no text after the front matter" >&2
    bad=1
  fi
done <<LIST
$added
LIST

[ "$bad" -eq 0 ] && echo "changelog: ok ($(echo "$added" | wc -l | tr -d ' ') new entr(y/ies))"
exit "$bad"
