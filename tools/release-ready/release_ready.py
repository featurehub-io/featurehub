#!/usr/bin/env python3
"""Turns the release candidate in current-rc.txt into a release. Run it from anywhere; it works on the repository
it lives in (or --root).

  1. current-rc.txt: removes -RC / -RC1 / ... from the version
  2. docs/antora.yml: comments out the `prerelease:` line, and makes sure its version is the release
  3. docs/antora-playbook.yml: adds the release's tag (vX.Y.Z) to the list of versions the docs are built from
  4. runs backend/publish-apis.sh, then for every API that publishes a new version (a new entry in its
     infra/api-bucket/files/<api>/releases.json) raises the version in its source yaml to the next patch, so what is
     built next is not the version just published
  5. collects every file in changelog/ into CHANGELOG.md under the release version, and deletes them

Nothing is committed. Needs Python 3.8 or later and nothing else (the publish step needs Maven, as ever).
"""

import argparse
import json
import re
import subprocess
import sys
from pathlib import Path

# the source yaml whose info.version is published, and where its published versions are listed
APIS = {
    "edge": "backend/edge-api/sse-api.yaml",
    "mrapi": "backend/mr-api/mr-api.yaml",
    "messaging": "backend/messaging-api/messaging-api.yaml",
    "webhooks": "backend/enricher-api/enricher-api.yaml",
}
RELEASES_DIR = "infra/api-bucket/files"

# changelog type -> heading, in the order they appear. `none` is accepted but never listed.
CHANGELOG_TYPES = {
    "breaking": "Breaking changes",
    "security": "Security",
    "feature": "Features",
    "improvement": "Improvements",
    "bugfix": "Bug fixes",
    "docs": "Documentation",
    "none": None,
}
CHANGELOG_HEADER = "# Changelog\n"


class ReleaseError(Exception):
    pass


def release_version(rc_text):
    """1.12.0-RC, 1.12.0-rc2 -> 1.12.0"""
    version = re.sub(r"-rc\d*$", "", rc_text.strip(), flags=re.IGNORECASE)
    if not re.fullmatch(r"\d+\.\d+\.\d+", version):
        raise ReleaseError("current-rc.txt holds '%s', which is not a version such as 1.12.0-RC" % rc_text.strip())
    return version


def comment_out_prerelease(text):
    return re.sub(r"^(prerelease:)", r"#\1", text, flags=re.MULTILINE)


def set_antora_version(text, version):
    return re.sub(r"^version:.*$", "version: %s" % version, text, count=1, flags=re.MULTILINE)


def add_playbook_tag(text, version):
    """Adds `- v<version>` after the last tag of the FeatureHub source (the list ending before `start_path: docs`)."""
    tag = "v" + version
    if re.search(r"^\s*- %s\s*$" % re.escape(tag), text, flags=re.MULTILINE):
        return text
    lines = text.split("\n")
    for i, line in enumerate(lines):
        if line.strip() == "start_path: docs":
            j = i - 1
            while j >= 0 and not re.match(r"\s*- v\d", lines[j]):
                j -= 1
            if j < 0:
                break
            indent = re.match(r"\s*", lines[j]).group(0)
            lines.insert(j + 1, "%s- %s" % (indent, tag))
            return "\n".join(lines)
    raise ReleaseError("could not find the list of version tags in docs/antora-playbook.yml")


def read_versions(root):
    """The versions each API's releases.json lists, as a set per API (empty if it has none yet)."""
    result = {}
    for api in APIS:
        f = root / RELEASES_DIR / api / "releases.json"
        result[api] = set(json.loads(f.read_text())["versions"]) if f.exists() else set()
    return result


def source_version(text):
    m = re.search(r"^info:.*?^  version:\s*[\"']?([\d.]+)[\"']?", text, flags=re.MULTILINE | re.DOTALL)
    if not m:
        raise ReleaseError("no info.version found")
    return m.group(1)


def next_patch(version):
    major, minor, patch = (int(p) for p in version.split("."))
    return "%d.%d.%d" % (major, minor, patch + 1)


def set_source_version(text, version):
    return re.sub(r"(^info:.*?^  version:\s*)[\"']?[\d.]+[\"']?", lambda m: '%s"%s"' % (m.group(1), version),
                  text, count=1, flags=re.MULTILINE | re.DOTALL)


def bump_published(root, before, after):
    """For each API that has new versions, raises its source version to the patch after the highest of them (or after
    its own, if that is higher). Returns {api: (old, new)}."""
    bumped = {}
    for api, source in APIS.items():
        new_versions = after[api] - before[api]
        if not new_versions:
            continue
        f = root / source
        text = f.read_text()
        current = source_version(text)
        highest = max(new_versions | {current}, key=lambda v: tuple(int(p) for p in v.split(".")))
        new = next_patch(highest)
        f.write_text(set_source_version(text, new))
        bumped[api] = (current, new)
    return bumped


def read_entry(path):
    """-> (type, text). Raises ReleaseError for a file that is not a valid entry."""
    lines = path.read_text().split("\n")
    if not lines or lines[0].strip() != "---":
        raise ReleaseError("%s: must start with a --- front matter line" % path.name)
    try:
        end = next(i for i in range(1, len(lines)) if lines[i].strip() == "---")
    except StopIteration:
        raise ReleaseError("%s: front matter is not closed with ---" % path.name)
    # every type: line counts, whatever its value, as in tools/check-changelog.sh
    kinds = [line[len("type:"):].strip() for line in lines[1:end] if line.startswith("type:")]
    if len(kinds) > 1:
        raise ReleaseError("%s: has %d type: lines, it must have exactly one" % (path.name, len(kinds)))
    kind = kinds[0] if kinds else None
    if kind not in CHANGELOG_TYPES:
        raise ReleaseError("%s: type must be one of %s, not %s" % (path.name, ", ".join(CHANGELOG_TYPES), kind))
    text = "\n".join(lines[end + 1:]).strip()
    if not text:
        raise ReleaseError("%s: has no text after the front matter" % path.name)
    return kind, text


def changelog_files(root):
    folder = root / "changelog"
    if not folder.is_dir():
        return []
    return sorted(p for p in folder.glob("*.md") if p.name.lower() != "readme.md")


def render_section(version, entries):
    """entries: [(type, text)] -> the Markdown for one version"""
    out = ["## %s" % version, ""]
    listed = False
    for kind, heading in CHANGELOG_TYPES.items():
        items = [text for k, text in entries if k == kind]
        if not heading or not items:
            continue
        listed = True
        out += ["### %s" % heading, ""]
        for text in items:
            first, *rest = text.split("\n")
            out.append("- " + first)
            out += [("  " + line) if line.strip() else "" for line in rest]
        out.append("")
    if not listed:
        out += ["No user visible changes were recorded.", ""]
    return "\n".join(out)


def add_to_changelog(existing, version, section):
    """Newest version first, straight after the title."""
    if re.search(r"^## %s\s*$" % re.escape(version), existing, flags=re.MULTILINE):
        raise ReleaseError("CHANGELOG.md already has a section for %s" % version)
    if not existing.strip():
        existing = CHANGELOG_HEADER
    m = re.search(r"^## ", existing, flags=re.MULTILINE)
    if m:
        return existing[:m.start()] + section + "\n" + existing[m.start():]
    return existing.rstrip("\n") + "\n\n" + section


def run(root, publish=True):
    rc_file = root / "current-rc.txt"
    version = release_version(rc_file.read_text())

    # read and check everything we will change the repository for before changing anything
    files = changelog_files(root)
    entries = [read_entry(f) for f in files]
    changelog = root / "CHANGELOG.md"
    new_changelog = add_to_changelog(changelog.read_text() if changelog.exists() else "", version,
                                     render_section(version, entries))
    playbook = root / "docs/antora-playbook.yml"
    new_playbook = add_playbook_tag(playbook.read_text(), version)

    # if anything below fails, put these back, so a retry starts from the same place
    antora = root / "docs/antora.yml"
    originals = {p: p.read_text() for p in (rc_file, antora, playbook)}
    try:
        rc_file.write_text(version + "\n")
        print("current-rc.txt -> %s" % version)

        antora.write_text(set_antora_version(comment_out_prerelease(antora.read_text()), version))
        print("docs/antora.yml: prerelease commented out, version %s" % version)

        playbook.write_text(new_playbook)
        print("docs/antora-playbook.yml: v%s listed" % version)

        if publish:
            before = read_versions(root)
            subprocess.run(["sh", "backend/publish-apis.sh"], cwd=str(root), check=True)
            bumped = bump_published(root, before, read_versions(root))
            for api, (old, new) in bumped.items():
                print("%s API published a new version, %s -> %s in %s" % (api, old, new, APIS[api]))
            if not bumped:
                print("no API published a new version")
        else:
            print("skipped publishing the APIs")
    except BaseException as e:
        # anything at all, Ctrl-C and a broken releases.json included
        for path, text in originals.items():
            path.write_text(text)
        if not isinstance(e, (subprocess.CalledProcessError, OSError)):
            raise
        raise ReleaseError("publishing the APIs failed (%s). current-rc.txt, docs/antora.yml and "
                           "docs/antora-playbook.yml are as they were, and the changelog entries are untouched. Some "
                           "APIs may already have been published: look at `git status` under infra/ and backend/, "
                           "undo with `git checkout -- infra backend`, check what `git clean -nd infra/api-bucket/files` "
                           "would remove and remove it with `git clean -fd infra/api-bucket/files`, and run again." % e)

    changelog.write_text(new_changelog)
    for f in files:
        f.unlink()
    print("CHANGELOG.md: %d entr%s added under %s, files removed from changelog/" %
          (len(files), "y" if len(files) == 1 else "ies", version))
    if not files:
        print("warning: changelog/ had no entries", file=sys.stderr)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[2],
                        help="the repository (default: the one this script is in)")
    parser.add_argument("--no-publish", action="store_true", help="skip backend/publish-apis.sh and the version bumps")
    args = parser.parse_args(argv)
    try:
        run(args.root, publish=not args.no_publish)
    except ReleaseError as e:
        print("release-ready: %s" % e, file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
