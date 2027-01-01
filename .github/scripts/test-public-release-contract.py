#!/usr/bin/env python3
"""Guard the public release contract without Android builds or credentials."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]
VERIFIED_EXP = "0.1.0-exp-c34ddeea1260"
VERIFIED_SHA = "54e84552dbb1dc94c08c0e51deb7ce790ce5b721b00e136792d73d21cf82ba94"
CORE_PIN = "0.1.0-exp-0da0bf8b156e"
CORE_SHA = "274d5549e4918b3be87618b368bcd51a68c9b189e5e4a87ead7b5eaf1c52bcb7"

def allowed_updater(version, minimum):
    return version == VERIFIED_EXP or (
        re.fullmatch(r"\d+(?:\.\d+){2,}", version) is not None and
        tuple(map(int, version.split("."))) >= minimum
    )

def declared_updater_pins(build):
    return re.findall(r'implementation\("dev\.n2k02:updater:([^"]+)"\)', build)

class PublicReleaseContract(unittest.TestCase):
    def test_only_verified_experiment_can_bypass_numeric_floor(self):
        self.assertTrue(allowed_updater(VERIFIED_EXP, (0, 1, 54)))
        self.assertTrue(allowed_updater("0.1.54", (0, 1, 54)))
        self.assertTrue(allowed_updater("0.2.0", (0, 1, 54)))
        for bad in ("0.1.53", "0.1.0", "0.1.0-exp-15094e780544", "0.1.0-exp-a75ac468a5be", "0.1.0-exp-a75ac468a5bf",
                    "0.1.0-exp-c34ddeea1260-SNAPSHOT", "0.1.+", "latest.release", ""):
            self.assertFalse(allowed_updater(bad, (0, 1, 54)), bad)

    def test_token_free_source(self):
        for p in (ROOT / '.github/workflows').glob('*.yml'):
            source = p.read_text()
            self.assertNotIn('secrets.ANDROID_DISTRIBUTION_TOKEN', source, str(p))
            self.assertNotIn('publish-distribution.sh', source, str(p))
        self.assertFalse((ROOT / '.github/scripts/publish-distribution.sh').exists())

    def test_runtime_uses_public_release_adapter(self):
        build = (ROOT / 'app/build.gradle.kts').read_text()
        versions = declared_updater_pins(build)
        self.assertEqual(len(versions), 1)
        self.assertTrue(all(allowed_updater(v, (0, 1, 34)) for v in versions))
        if VERIFIED_EXP in versions:
            self.assertIn(VERIFIED_SHA, build)
            self.assertIn('jni/$abi/libn2k02_updater_metadata.so', build)
            self.assertIn('0.1.0-exp-3139415ce1d1', build)
            self.assertIn('426a6b5dd71dda1f6a7221676200f83f42cdf63e02c12fad1928fc01744403e5', build)
            self.assertIn('dependsOn(verifyDashboardThemeArtifact)', build)
            self.assertIn(CORE_PIN, build)
            self.assertIn(CORE_SHA, build)
            self.assertIn('dependsOn(verifyUpdaterArtifact, verifyNetworkCoreArtifact)', build)
            self.assertIn('requested.version == networkCoreVersion', build)
            self.assertIn('if (name.endsWith("RuntimeClasspath"))', build)
        for p in (ROOT / 'app/src').rglob('*.kt'):
            if '/test/' not in str(p):
                self.assertNotIn('publishedSource = PublishedUpdateSource(', p.read_text(), str(p))

    def test_published_updater_regression_floor_and_resolved_guard(self):
        build = (ROOT / 'app/build.gradle.kts').read_text()
        # Do not silently regress below the validated updater release.
        pins = declared_updater_pins(build)
        self.assertEqual(len(pins), 1)
        self.assertTrue(allowed_updater(pins[0], (0, 1, 54)))
        # The resolved guard must agree with the single declared pin and must
        # verify compile/runtime for both Android variants, not just the source.
        self.assertIn(f'"updater" to "{pins[0]}"', build)
        self.assertIn('listOf("debugCompileClasspath", "debugRuntimeClasspath", "releaseCompileClasspath", "releaseRuntimeClasspath")', build)
        self.assertIn('incoming.resolutionResult.allComponents', build)
        self.assertIn('actual.isNotEmpty() && actual.all { it.version == version }', build)
        self.assertIn('dependsOn(verifyComposeMaterial3RuntimeAbi)', build)

    def test_stable_has_one_automatic_trigger(self):
        build = (ROOT / '.github/workflows/build.yml').read_text()
        events = re.search(r'(?m)^on:\n((?:[ \t].*\n)+)', build).group(1)
        self.assertEqual(
            set(re.findall(r'(?m)^  (\w+):', events)),
            {'push', 'pull_request', 'workflow_dispatch'},
        )
        self.assertRegex(events, r'(?m)^  push:\n    branches: \[\s*main\s*\]$')
        self.assertRegex(
            events, r'(?m)^    types: \[opened, synchronize, reopened\]$'
        )
        self.assertNotIn('pull_request_target', build)
        self.assertIn(
            "github.event_name != 'pull_request' || "
            "github.event.pull_request.head.repo.full_name == github.repository",
            build,
        )

    def test_both_channels_keep_real_version_metadata(self):
        workflows = [p.read_text() for p in (ROOT / '.github/workflows').glob('*.yml')]
        publishers = [t for t in workflows if '--notes-file release-notes.md' in t or 'body_path: release-notes.md' in t]
        self.assertTrue(publishers)
        for t in publishers:
            self.assertIn('Version code:', t)
            self.assertIn('--prerelease', t)
            self.assertIn('--latest=false', t)
            self.assertRegex(t, r'(make_latest: true|--latest[)\s])')

if __name__ == '__main__':
    unittest.main()
