#!/usr/bin/env python3
"""Sums up the unit tests and lint of a build, failures first."""
from pathlib import Path
from xml.etree import ElementTree

total, failed = 0, []
for report in sorted(Path(".").glob("*/build/test-results/**/*.xml")):
    for case in ElementTree.parse(report).getroot().iter("testcase"):
        total += 1
        for kind in ("failure", "error"):
            for f in case.findall(kind):
                failed.append((report.parts[0], f"{case.get('classname').rsplit('.', 1)[-1]}.{case.get('name')}", (f.text or f.get("message") or "")[:1800]))
print(f"# {total - len(failed)} of {total} unit tests passed\n")
for module, name, text in failed:
    print(f"## {module}: {name}\n\n```\n{text}\n```\n")
for report in sorted(Path(".").glob("*/build/reports/lint-results-*.txt")):
    print(f"## Lint, {report.parts[0]}\n\n```\n{report.read_text()[:6000]}\n```\n")
