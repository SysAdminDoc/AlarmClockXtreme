import argparse
import unittest

from scripts import osv_gradle_audit as audit


class OsvGradleAuditTest(unittest.TestCase):
    def test_default_targets_cover_release_runtime_graphs(self):
        args = argparse.Namespace(target=None, project=None, configuration=None)

        self.assertEqual(
            audit.DEFAULT_TARGETS,
            audit.targets_from_args(args),
        )

    def test_configuration_only_defaults_to_app_project(self):
        args = argparse.Namespace(
            target=None,
            project=None,
            configuration="fdroidReleaseRuntimeClasspath",
        )

        self.assertEqual(
            (audit.GradleTarget(":app", "fdroidReleaseRuntimeClasspath"),),
            audit.targets_from_args(args),
        )

    def test_parse_target_spec_keeps_nested_project_path(self):
        self.assertEqual(
            audit.GradleTarget(":wear", "releaseRuntimeClasspath"),
            audit.parse_target_spec(":wear:releaseRuntimeClasspath"),
        )

    def test_parse_target_spec_rejects_missing_project(self):
        with self.assertRaises(ValueError):
            audit.parse_target_spec("releaseRuntimeClasspath")

    def test_target_cannot_be_mixed_with_project_configuration(self):
        args = argparse.Namespace(
            target=[":wear:releaseRuntimeClasspath"],
            project=":app",
            configuration=None,
        )

        with self.assertRaises(ValueError):
            audit.targets_from_args(args)

    def test_affected_target_labels_identifies_each_runtime_graph(self):
        dependency = audit.Dependency("androidx.room", "room-runtime", "2.6.1")
        target_dependencies = {
            audit.GradleTarget(":app", "playReleaseRuntimeClasspath"): {dependency},
            audit.GradleTarget(":app", "fdroidReleaseRuntimeClasspath"): set(),
            audit.GradleTarget(":wear", "releaseRuntimeClasspath"): {dependency},
        }

        self.assertEqual(
            [
                ":app:playReleaseRuntimeClasspath",
                ":wear:releaseRuntimeClasspath",
            ],
            audit.affected_target_labels(dependency, target_dependencies),
        )

    def test_vulnerability_ids_handles_missing_id(self):
        self.assertEqual(
            "GHSA-test, <unknown>",
            audit.vulnerability_ids([{"id": "GHSA-test"}, {}]),
        )

    def test_jackson_54515_override_only_suppresses_patched_2_18_line(self):
        dependency = audit.Dependency(
            "com.fasterxml.jackson.core",
            "jackson-databind",
            "2.18.9",
        )

        override = audit.resolved_advisory_override(
            dependency,
            {"id": "GHSA-5jmj-h7xm-6q6v"},
        )

        self.assertIsNotNone(override)
        self.assertFalse(audit.is_jackson_54515_patched("2.18.8"))

    def test_jackson_54515_override_does_not_mask_affected_later_lines(self):
        self.assertFalse(audit.is_jackson_54515_patched("2.19.4"))
        self.assertFalse(audit.is_jackson_54515_patched("2.21.4"))
        self.assertTrue(audit.is_jackson_54515_patched("2.21.5"))
        self.assertTrue(audit.is_jackson_54515_patched("2.22.1"))

    def test_ghsa_range_matcher_handles_compound_and_upper_bounds(self):
        self.assertTrue(audit.version_in_ghsa_range("1.8.1", "<= 1.9.2"))
        self.assertFalse(audit.version_in_ghsa_range("1.9.3", "<= 1.9.2"))
        self.assertTrue(audit.version_in_ghsa_range("2.18.11", ">= 2.10.0, <= 2.18.11"))
        self.assertFalse(audit.version_in_ghsa_range("2.21.10", ">= 2.10.0, <= 2.18.11"))
        self.assertTrue(audit.version_in_ghsa_range("33.7.2-android", ">= 13.0, <= 33.7.2-jre"))
        self.assertFalse(audit.version_in_ghsa_range("33.8.0-android", ">= 13.0, <= 33.7.2-jre"))
        # Space-separated, unicode, hyphen, multi-branch upper bounds, ==, bare equality, pre-releases
        self.assertTrue(audit.version_in_ghsa_range("1.8.1", ">= 1.7.6 <= 1.9.2"))
        self.assertFalse(audit.version_in_ghsa_range("1.9.3", ">= 1.7.6 <= 1.9.2"))
        self.assertTrue(audit.version_in_ghsa_range("1.8.1", "1.7R3 ≤ v ≤ 1.9.1"))
        self.assertFalse(audit.version_in_ghsa_range("1.9.3", "1.7R3 ≤ v ≤ 1.9.1"))
        self.assertTrue(audit.version_in_ghsa_range("2.18.0", "2.10.0 - 2.18.7"))
        self.assertFalse(audit.version_in_ghsa_range("2.23.1", "2.10.0 - 2.18.7"))
        self.assertTrue(audit.version_in_ghsa_range("1.8.0", "<1.8.1,<1.7.15.1,<1.7.14.1"))
        self.assertFalse(audit.version_in_ghsa_range("1.9.3", "<1.8.1,<1.7.15.1,<1.7.14.1"))
        self.assertTrue(audit.version_in_ghsa_range("1.9.2", "== 1.9.2"))
        self.assertTrue(audit.version_in_ghsa_range("1.9.2", "1.9.2"))
        self.assertTrue(audit.version_in_ghsa_range("2.23.0-rc1", "< 2.23.0"))
        self.assertTrue(audit.version_in_ghsa_range("2.23.0-alpha", "< 2.23.0"))
        self.assertFalse(audit.version_in_ghsa_range("2.23.0", "<= 2.23.0-rc1"))

    def test_lockfile_dependencies_filters_by_configuration(self):
        from pathlib import Path
        import tempfile

        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "app").mkdir()
            (root / "app" / "gradle.lockfile").write_text(
                "# comment\n"
                "org.mozilla:rhino:1.9.3=playReleaseRuntimeClasspath\n"
                "com.google.guava:guava:33.8.0-android=fdroidReleaseRuntimeClasspath,playReleaseRuntimeClasspath\n"
                "empty=\n",
                encoding="utf-8",
            )
            play = audit.lockfile_dependencies(root, ":app", "playReleaseRuntimeClasspath")
            fdroid = audit.lockfile_dependencies(root, ":app", "fdroidReleaseRuntimeClasspath")
            self.assertEqual(
                {
                    audit.Dependency("org.mozilla", "rhino", "1.9.3"),
                    audit.Dependency("com.google.guava", "guava", "33.8.0-android"),
                },
                play,
            )
            self.assertEqual(
                {audit.Dependency("com.google.guava", "guava", "33.8.0-android")},
                fdroid,
            )
            with self.assertRaises(ValueError):
                audit.lockfile_dependencies(root, ":app", "nonexistentClasspath")


if __name__ == "__main__":
    unittest.main()
