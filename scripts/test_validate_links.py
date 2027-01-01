#!/usr/bin/env python3
"""Unit tests of validate_links.py: valid and broken links, places without links, templates, the user
manual and the correction after archiving a change.

Usage: python3 scripts/test_validate_links.py
"""

from __future__ import annotations

import contextlib
import io
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import validate_links as check  # noqa: E402

ARCHIVED = "openspec/changes/archive/2026-12-01-us-001-login"


class ValidateLinksTest(unittest.TestCase):
    def setUp(self) -> None:
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.write("adrs/ADR-001-a.md", "# A\n\n## X `y`: z\n\n## X `y`: z\n\n```sh\n# Code\n```\n")
        check.anchors.cache_clear()

    def write(self, file: str, text: str) -> None:
        path = self.root / file
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def read(self, file: str) -> str:
        return (self.root / file).read_text(encoding="utf-8")

    def run_check(self, *arguments: str) -> tuple[int, str]:
        files = sorted(str(p.relative_to(self.root)) for p in self.root.rglob("*.md"))
        output = io.StringIO()
        with mock.patch.object(check, "markdown_files", return_value=files), contextlib.redirect_stdout(output):
            code = check.main(list(arguments), self.root)
        return code, output.getvalue()

    def assert_valid(self, file: str, text: str) -> None:
        self.write(file, text)
        code, output = self.run_check()
        self.assertEqual(0, code, output)

    def assert_broken(self, file: str, text: str, entry: str) -> None:
        self.write(file, text)
        code, output = self.run_check()
        self.assertEqual(1, code, output)
        self.assertIn(entry, output)

    def test_valid_links(self) -> None:
        self.assert_valid("docs/a.md", "[a](../adrs/ADR-001-a.md#x-y-z) [`b`](<../adrs/>) [c [d]](/adrs/ADR-001-a.md \"T\")\n"
                                       "[w](https://example.org) [m](mailto:a@example.org) [h](#h)\n\n[r]: ../adrs/ADR-001-a.md\n\n## H\n")

    def test_broken_link_with_line(self) -> None:
        self.assert_broken("docs/a.md", "# A\n\n[a](../adrs/ADR-002-b.md)\n", "docs/a.md:3: ../adrs/ADR-002-b.md")

    def test_broken_reference_and_image(self) -> None:
        self.assert_broken("docs/a.md", "[r]: missing.md\n", "docs/a.md:1: missing.md")
        self.assert_broken("docs/a.md", "![i](missing.png)\n", "docs/a.md:1: missing.png")

    def test_link_out_of_the_repository_is_broken(self) -> None:
        self.assert_broken("docs/a.md", "[a](../../etc)\n", "../../etc")

    def test_heading(self) -> None:
        self.assert_valid("docs/a.md", "[a](../adrs/ADR-001-a.md#x-y-z-1)\n")
        self.assert_broken("docs/a.md", "[a](../adrs/ADR-001-a.md#x-y-z-2)\n", "#x-y-z-2 (heading missing)")
        self.assert_broken("docs/a.md", "[a](../adrs/ADR-001-a.md#code)\n", "#code (heading missing)")
        self.assert_broken("docs/a.md", "# A\n\n[a](#b)\n", "docs/a.md:3: #b (heading missing)")

    def test_number_of_the_text(self) -> None:
        self.write("concept/20-entities/07-goals.md", "")
        self.assert_valid("docs/a.md", "[ADR-001](../adrs/ADR-001-a.md) [§7.2 Goals](../concept/20-entities/07-goals.md)\n")
        self.assert_broken("docs/a.md", "[ADR-002: A](../adrs/ADR-001-a.md)\n", "(the text names ADR-002)")
        self.assert_broken("docs/a.md", "[§8 Roles](../concept/20-entities/07-goals.md)\n", "(the text names §8)")

    def test_code_and_comments_hold_no_links(self) -> None:
        self.assert_valid("docs/a.md", "```md\n[a](x.md)\n```\n\n`[a](x.md)` ``[`a`](x.md)``\n\n<!-- [a](x.md)\n -->\n")

    def test_link_after_code_is_checked(self) -> None:
        self.assert_broken("docs/a.md", "```md\ncode\n```\n\n`code` [a](x.md)\n", "docs/a.md:5: x.md")

    def test_template_counts_from_the_document_made_from_it(self) -> None:
        self.write("requirements/use-cases/UC-01-a.md", "")
        self.assert_valid("templates/user-story.template.md", "[u](../use-cases/UC-NN-...) [a](../../adrs/ADR-001-a.md)\n")
        self.assert_broken("templates/user-story.template.md", "[u](../missing/UC-NN-...)\n", "../missing/UC-NN-...")

    def test_placeholder_outside_a_template_is_broken(self) -> None:
        self.assert_broken("docs/a.md", "[u](../adrs/ADR-NNN-...)\n", "../adrs/ADR-NNN-...")

    def test_manual(self) -> None:
        self.write("manual/usage/index.md", "")
        self.write("manual/usage/login.md", "## Y {#x}\n\n## Öffnen\n")
        self.write("manual/public/logo.svg", "")
        self.assert_valid("manual/setup/a.md", "[a](../usage/login#x) [o](../usage/login#offnen) [b](/usage/) [c](/logo.svg) [d](../api/reference/get)\n")
        self.assert_broken("manual/setup/a.md", "[a](../usage/logout)\n", "manual/setup/a.md:1: ../usage/logout")

    def test_fix_after_archiving(self) -> None:
        self.write(f"{ARCHIVED}/design.md", "## D1\n")
        self.write(f"{ARCHIVED}/proposal.md", "[a](../../../adrs/ADR-001-a.md#x-y-z) [d](design.md) `[a](../../../adrs/ADR-001-a.md)`\n")
        self.write("adrs/ADR-002-b.md", "[d](../openspec/changes/us-001-login/design.md#d1)\n")
        self.assertEqual(1, self.run_check()[0])
        code, output = self.run_check("--fix")
        self.assertEqual(0, code, output)
        self.assertIn("Corrected: 2 links", output)
        self.assertEqual("[a](../../../../adrs/ADR-001-a.md#x-y-z) [d](design.md) `[a](../../../adrs/ADR-001-a.md)`\n",
                         self.read(f"{ARCHIVED}/proposal.md"))
        self.assertEqual(f"[d](../{ARCHIVED}/design.md#d1)\n", self.read("adrs/ADR-002-b.md"))
        self.assertIn("Corrected: 0 links", self.run_check("--fix")[1])

    def test_fix_leaves_other_broken_links(self) -> None:
        self.write(f"{ARCHIVED}/proposal.md", "[a](../../../adrs/ADR-009-x.md)\n")
        self.write("docs/a.md", "[a](adrs/ADR-001-a.md)\n")
        code, output = self.run_check("--fix")
        self.assertEqual(1, code)
        self.assertIn("Corrected: 0 links", output)
        self.assertEqual("[a](adrs/ADR-001-a.md)\n", self.read("docs/a.md"))

    def test_unknown_argument(self) -> None:
        self.assertEqual(2, self.run_check("--all")[0])


if __name__ == "__main__":
    unittest.main()
