"""Run with: python3 -m unittest test_release_ready (from this directory)."""

import json
import tempfile
import unittest
from pathlib import Path

import release_ready as rr

PLAYBOOK = """content:
  sources:
    - url: https://github.com/featurehub-io/featurehub
      branches:
        - main
      tags:
        - v1.10.2
        - v1.11.0
      start_path: docs
    - url: https://github.com/featurehub-io/featurehub-saas-docs
      branches:
        - master
      start_path: docs
"""

ANTORA = "name: featurehub\nversion: 1.11.0\nstart_page: ROOT:index.adoc\nprerelease: -rc\n# comment\n"
API = 'openapi: 3.0.1\ninfo:\n  title: Ling API\n  description: kwong pastry\n  version: "1.1.10"\npaths: {}\n'


class VersionTest(unittest.TestCase):
    def test_strips_rc_suffixes(self):
        for rc in ["1.12.0-RC", "1.12.0-RC1", "1.12.0-rc12", "1.12.0\n", "1.12.0"]:
            self.assertEqual("1.12.0", rr.release_version(rc), rc)

    def test_rejects_non_versions(self):
        for bad in ["", "1.12-RC", "1.12.0-beta", "latest"]:
            with self.assertRaises(rr.ReleaseError):
                rr.release_version(bad)

    def test_prerelease_commented_once(self):
        once = rr.comment_out_prerelease(ANTORA)
        self.assertIn("\n#prerelease: -rc\n", once)
        self.assertEqual(once, rr.comment_out_prerelease(once))
        self.assertIn("# comment", once)

    def test_antora_version(self):
        self.assertIn("version: 1.12.0\n", rr.set_antora_version(ANTORA, "1.12.0"))

    def test_playbook_tag_goes_after_the_last_featurehub_tag_only(self):
        out = rr.add_playbook_tag(PLAYBOOK, "1.12.0")
        self.assertIn("        - v1.11.0\n        - v1.12.0\n      start_path: docs\n    - url: https://github.com/featurehub-io/featurehub-saas", out)
        self.assertEqual(out, rr.add_playbook_tag(out, "1.12.0"))

    def test_next_patch_and_source_version(self):
        self.assertEqual("1.1.11", rr.next_patch("1.1.10"))
        self.assertEqual("1.1.10", rr.source_version(API))
        self.assertIn('  version: "1.1.11"\npaths', rr.set_source_version(API, "1.1.11"))
        self.assertIn("title: Ling API", rr.set_source_version(API, "1.1.11"))


class ChangelogTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.root = Path(self.dir.name)
        (self.root / "changelog").mkdir()

    def tearDown(self):
        self.dir.cleanup()

    def entry(self, name, kind, text):
        (self.root / "changelog" / name).write_text("---\ntype: %s\n---\n%s\n" % (kind, text))

    def test_entry_must_be_valid(self):
        p = self.root / "changelog" / "x.md"
        for bad in ["no front matter", "---\ntype: feature\nnever closed", "---\ntype: fixed\n---\ntext",
                    "---\ntype: bugfix\n---\n  \n"]:
            p.write_text(bad)
            with self.assertRaises(rr.ReleaseError, msg=bad):
                rr.read_entry(p)

    def test_two_type_lines_are_refused(self):
        p = self.root / "changelog" / "x.md"
        p.write_text("---\ntype: bugfix\ntype: feature\n---\ntext")
        with self.assertRaises(rr.ReleaseError):
            rr.read_entry(p)

    def test_a_second_type_line_with_no_value_is_refused(self):
        # check-changelog.sh counts every type: line, whatever its value, so this has to be refused here too
        p = self.root / "changelog" / "x.md"
        for bad in ["---\ntype: bugfix\ntype:\n---\ntext", "---\ntype:\ntype: bugfix\n---\ntext",
                    "---\ntype: bugfix\ntype: bug fix\n---\ntext"]:
            p.write_text(bad)
            with self.assertRaises(rr.ReleaseError, msg=bad):
                rr.read_entry(p)

    def test_section_groups_by_type_in_order_and_skips_none(self):
        section = rr.render_section("1.12.0", [
            ("bugfix", "Group save keeps the roles of Orm."),
            ("feature", "Tokens for Ling.\nSecond line."),
            ("none", "refactor"),
            ("breaking", "Old API removed."),
        ])
        self.assertLess(section.index("Breaking changes"), section.index("Features"))
        self.assertLess(section.index("Features"), section.index("Bug fixes"))
        self.assertIn("- Tokens for Ling.\n  Second line.", section)
        self.assertNotIn("refactor", section)

    def test_only_none_entries_say_so(self):
        self.assertIn("No user visible changes", rr.render_section("1.12.0", [("none", "x")]))

    def test_newest_version_goes_first_and_duplicates_are_refused(self):
        first = rr.add_to_changelog("", "1.11.0", "## 1.11.0\n\n- a\n")
        second = rr.add_to_changelog(first, "1.12.0", "## 1.12.0\n\n- b\n")
        self.assertTrue(second.startswith("# Changelog"))
        self.assertLess(second.index("## 1.12.0"), second.index("## 1.11.0"))
        with self.assertRaises(rr.ReleaseError):
            rr.add_to_changelog(second, "1.12.0", "x")


class RunTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.root = Path(self.dir.name)
        w = lambda p, t: (self.root / p).parent.mkdir(parents=True, exist_ok=True) or (self.root / p).write_text(t)
        w("current-rc.txt", "1.12.0-RC\n")
        w("docs/antora.yml", ANTORA)
        w("docs/antora-playbook.yml", PLAYBOOK)
        w("changelog/README.md", "readme")
        w("changelog/tokens.md", "---\ntype: feature\n---\nLing's tokens.\n")
        w("changelog/orm.md", "---\ntype: bugfix\n---\nOrm's group.\n")
        for api, src in rr.APIS.items():
            w(src, API)
            w("%s/%s/releases.json" % (rr.RELEASES_DIR, api), json.dumps({"latest": "1.1.9", "versions": ["1.1.9"]}))

    def tearDown(self):
        self.dir.cleanup()

    def test_run_without_publishing(self):
        rr.run(self.root, publish=False)
        self.assertEqual("1.12.0\n", (self.root / "current-rc.txt").read_text())
        self.assertIn("#prerelease: -rc", (self.root / "docs/antora.yml").read_text())
        self.assertIn("- v1.12.0", (self.root / "docs/antora-playbook.yml").read_text())
        log = (self.root / "CHANGELOG.md").read_text()
        self.assertIn("## 1.12.0", log)
        self.assertIn("- Ling's tokens.", log)
        self.assertEqual(["README.md"], [p.name for p in (self.root / "changelog").iterdir()])

    def test_a_bad_entry_changes_nothing(self):
        (self.root / "changelog" / "bad.md").write_text("nope")
        with self.assertRaises(rr.ReleaseError):
            rr.run(self.root, publish=False)
        self.assertEqual("1.12.0-RC\n", (self.root / "current-rc.txt").read_text())
        self.assertFalse((self.root / "CHANGELOG.md").exists())

    def test_a_failed_publish_leaves_the_release_files_as_they_were(self):
        import subprocess
        from unittest import mock
        names = ["current-rc.txt", "docs/antora.yml", "docs/antora-playbook.yml"]
        before = {n: (self.root / n).read_text() for n in names}
        with mock.patch.object(rr.subprocess, "run", side_effect=subprocess.CalledProcessError(1, "sh")):
            with self.assertRaises(rr.ReleaseError):
                rr.run(self.root, publish=True)
        self.assertEqual(before, {n: (self.root / n).read_text() for n in names})
        self.assertTrue((self.root / "changelog" / "tokens.md").exists())
        self.assertFalse((self.root / "CHANGELOG.md").exists())

    def assert_publish_failure_restores(self, side_effect, expected):
        from unittest import mock
        names = ["current-rc.txt", "docs/antora.yml", "docs/antora-playbook.yml"]
        before = {n: (self.root / n).read_text() for n in names}
        with mock.patch.object(rr.subprocess, "run", side_effect=side_effect):
            with self.assertRaises(expected):
                rr.run(self.root, publish=True)
        self.assertEqual(before, {n: (self.root / n).read_text() for n in names})
        self.assertTrue((self.root / "changelog" / "tokens.md").exists())
        self.assertFalse((self.root / "CHANGELOG.md").exists())

    def test_ctrl_c_while_publishing_leaves_the_release_files_as_they_were(self):
        self.assert_publish_failure_restores(KeyboardInterrupt(), KeyboardInterrupt)

    def test_a_broken_releases_json_after_publishing_leaves_the_release_files_as_they_were(self):
        def publish(*args, **kwargs):
            (self.root / rr.RELEASES_DIR / "edge" / "releases.json").write_text("{not json")
        self.assert_publish_failure_restores(publish, ValueError)

    def test_only_apis_with_new_versions_are_bumped(self):
        before = rr.read_versions(self.root)
        after = {api: set(v) for api, v in before.items()}
        after["edge"].add("1.1.10")
        bumped = rr.bump_published(self.root, before, after)
        self.assertEqual({"edge": ("1.1.10", "1.1.11")}, bumped)
        self.assertIn('version: "1.1.11"', (self.root / rr.APIS["edge"]).read_text())
        self.assertIn('version: "1.1.10"', (self.root / rr.APIS["mrapi"]).read_text())


if __name__ == "__main__":
    unittest.main()
