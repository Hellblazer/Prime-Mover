import tempfile
import unittest
from pathlib import Path
from xml.etree import ElementTree

from check_reports import check_coverage, check_tests, validate


class ReportTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)

    def test_no_executed_tests(self):
        with self.assertRaises(ValueError):
            check_tests(self.root)
        for case in ("", "<testcase><skipped/></testcase>", "<testcase><failure/></testcase>"):
            with self.subTest(case=case), self.assertRaises(ValueError):
                (self.root / "TEST-empty.xml").write_text(f"<testsuite>{case}</testsuite>")
                check_tests(self.root)

    def test_coverage_needs_data(self):
        report = self.root / "jacoco.xml"
        with self.assertRaises(FileNotFoundError):
            check_coverage(report)
        for xml in ("", "<report/>", '<report><counter type="INSTRUCTION" covered="0"/></report>'):
            with self.subTest(xml=xml), self.assertRaises((ValueError, ElementTree.ParseError)):
                report.write_text(xml)
                check_coverage(report)

    def test_each_suite_must_supply_its_own_results(self):
        for module in ("framework", "transform", "janus", "desmoj-ish", "sim-agent", "benchmarks", "demo"):
            self.add_maven(module)
        validate(self.root, "unit")
        with self.assertRaisesRegex(ValueError, "maven-testing"):
            validate(self.root, "integration")
        with self.assertRaises(FileNotFoundError):
            validate(self.root, "coverage")
        self.add_maven("maven-testing")
        validate(self.root, "integration")
        validate(self.root, "coverage")

        plugins = self.root / "primemover-intellij-plugin"
        self.add_tests(plugins / "jps-plugin/build/test-results/unitTest")
        self.add_tests(plugins / "plugin/build/test-results/test")
        with self.assertRaisesRegex(ValueError, "plugin/build/test-results/unitTest"):
            validate(self.root, "plugins")
        self.add_tests(plugins / "plugin/build/test-results/unitTest")
        validate(self.root, "plugins")

    def add_tests(self, directory):
        directory.mkdir(parents=True)
        (directory / "TEST-ok.xml").write_text("<testsuite><testcase/></testsuite>")

    def add_maven(self, module):
        target = self.root / module / "target"
        self.add_tests(target / "surefire-reports")
        coverage = target / "site/jacoco"
        coverage.mkdir(parents=True)
        (coverage / "jacoco.xml").write_text('<report><counter type="INSTRUCTION" covered="1"/></report>')


if __name__ == "__main__":
    unittest.main()
