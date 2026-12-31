"""Require executed tests per suite and real JaCoCo data per tested Maven module."""

import argparse
from pathlib import Path
from xml.etree import ElementTree

UNIT = ("framework", "transform", "sim-agent", "janus", "desmoj-ish")
INTEGRATION = ("demo", "maven-testing", "benchmarks")
PLUGINS = ("jps-plugin", "plugin")


def check_tests(directory: Path) -> None:
    executed = 0
    for report in directory.glob("TEST-*.xml"):
        suite = ElementTree.parse(report).getroot()
        for case in suite.iter("testcase"):
            if case.find("failure") is not None or case.find("error") is not None:
                raise ValueError(f"Failed test in {report}")
            if case.find("skipped") is None:
                executed += 1
    if not executed:
        raise ValueError(f"No executed tests in {directory}")


def check_coverage(report: Path) -> None:
    root = ElementTree.parse(report).getroot()
    counter = root.find("counter[@type='INSTRUCTION']")
    if root.tag != "report" or counter is None or int(counter.get("covered", "0")) <= 0:
        raise ValueError(f"No covered instructions in {report}")


def validate(root: Path, group: str) -> None:
    if group == "coverage":
        for module in UNIT + INTEGRATION:
            check_coverage(root / module / "target/site/jacoco/jacoco.xml")
    elif group == "plugins":
        for module in PLUGINS:
            check_tests(root / "primemover-intellij-plugin" / module / "build/test-results/unitTest")
    else:
        for module in {"unit": UNIT, "integration": INTEGRATION}[group]:
            check_tests(root / module / "target/surefire-reports")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("groups", nargs="+", choices=("unit", "plugins", "integration", "coverage"))
    parser.add_argument("--root", type=Path, default=Path.cwd())
    args = parser.parse_args()
    for group in args.groups:
        validate(args.root, group)
