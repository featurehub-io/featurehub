"""Run with: python3 -m unittest test_check_changelog (from this directory). Needs git and sh."""

import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "check-changelog.sh"
GIT = ["git", "-c", "user.email=ling@example.com", "-c", "user.name=Ling", "-c", "core.ignorecase=false"]


class CheckChangelogTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.root = Path(self.dir.name)
        self.git("init", "-q", "-b", "main")
        (self.root / "changelog").mkdir()
        (self.root / "changelog" / "README.md").write_text("readme")
        self.git("add", "-A")
        self.git("commit", "-qm", "base")
        self.git("checkout", "-qb", "feat")

    def tearDown(self):
        self.dir.cleanup()

    def git(self, *args):
        subprocess.run(GIT + list(args), cwd=self.root, check=True)

    def check(self, files, branch="feat"):
        # add the files to git directly, so names that differ only in case work on a case-insensitive file system
        for name, content in files.items():
            blob = subprocess.run(GIT + ["hash-object", "-w", "--stdin"], cwd=self.root, input=content, text=True,
                                  capture_output=True, check=True).stdout.strip()
            self.git("update-index", "--add", "--cacheinfo", "100644,%s,changelog/%s" % (blob, name))
        self.git("commit", "-qm", "change", "--allow-empty")
        return subprocess.run(["sh", str(SCRIPT), "main", "HEAD", branch], cwd=self.root,
                              capture_output=True, text=True)

    ok = "---\ntype: bugfix\n---\nOrm's group saves.\n"

    def test_valid_entry_passes(self):
        self.assertEqual(0, self.check({"orm.md": self.ok}).returncode)

    def test_no_entry_fails_but_release_branch_is_exempt(self):
        self.assertEqual(1, self.check({}).returncode)
        self.assertEqual(0, subprocess.run(["sh", str(SCRIPT), "main", "HEAD", "release/1.12"], cwd=self.root).returncode)

    def test_readme_in_any_case_is_not_an_entry(self):
        # release_ready.changelog_files skips these, so an entry with such a name would be dropped at release
        r = self.check({"readme.md": self.ok, "Readme.md": self.ok})
        self.assertEqual(1, r.returncode, r.stdout)

    def test_file_name_with_spaces(self):
        r = self.check({"fix group save.md": self.ok})
        self.assertEqual(0, r.returncode, r.stderr)

    def test_bad_file_with_spaces_is_named_whole(self):
        r = self.check({"fix group save.md": "no front matter"})
        self.assertEqual(1, r.returncode)
        self.assertIn("changelog/fix group save.md", r.stderr)

    def test_two_type_lines_are_refused(self):
        r = self.check({"orm.md": "---\ntype: bugfix\ntype: junk\n---\ntext\n"})
        self.assertEqual(1, r.returncode)
        r = self.check({"orm2.md": "---\ntype: junk\ntype: bugfix\n---\ntext\n"})
        self.assertEqual(1, r.returncode)


if __name__ == "__main__":
    unittest.main()
