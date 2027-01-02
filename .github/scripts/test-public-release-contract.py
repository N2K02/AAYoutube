#!/usr/bin/env python3
"""Guard the public release contract without Android builds or credentials."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]
VERIFIED_EXP = "0.1.0-exp-f5b2db900457"
VERIFIED_SHA = "c0e408f754269ff56a32f541b53ec6b8178c3f95a1398bb4c5550e55590b6fa4"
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
                    "0.1.0-exp-f5b2db900457-SNAPSHOT", "0.1.+", "latest.release", ""):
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
            self.assertIn('0.1.0-exp-bbf520932885', build)
            self.assertIn('dcb9757972cdc9c35683446157456371b9269a3ceb307e1c4f830e2b3878b812', build)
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

    def test_gecko_experimental_has_separate_verified_release_lane(self):
        build = (ROOT / '.github/workflows/build.yml').read_text()
        section = build.split('      - name: Publish signed Gecko experimental APK', 1)[1]
        self.assertIn("env.GECKO_ONLY == 'true'", section)
        self.assertIn('experimental-gecko-pr-$PR_NUMBER-run-$GITHUB_RUN_NUMBER', section)
        self.assertIn('AAYoutube-gecko-', section)
        self.assertIn('--prerelease --latest=false', section)
        self.assertIn('sha256sum "$APK"', section)
        self.assertLess(build.index('verify_gecko_apk.py'), build.index('      - name: Publish signed Gecko experimental APK'))
        self.assertLess(build.index('zipalign" -c -P 16'), build.index('      - name: Publish signed Gecko experimental APK'))

    def test_main_retains_two_independent_apks(self):
        build = (ROOT / '.github/workflows/build.yml').read_text()
        webview, gecko = build.split('\n  gecko-main:\n', 1)
        self.assertIn('tag_name: v${{ env.VERSION }}', webview)
        self.assertIn('make_latest: true', webview)
        self.assertIn('needs: build', gecko)
        self.assertIn("github.ref == 'refs/heads/main'", gecko)
        self.assertIn('VERSION_CODE: ${{ needs.build.outputs.version_code }}', gecko)
        self.assertIn('VERSION: ${{ needs.build.outputs.version }}', gecko)
        self.assertIn('APK_NAME: AAYoutube-gecko-', gecko)
        self.assertIn('tag_name: gecko-v', gecko)
        self.assertIn('make_latest: false', gecko)
        self.assertIn('prerelease: false', gecko)
        self.assertLess(gecko.index('verify_gecko_apk.py'), gecko.index('Publish signed Gecko main APK'))
        for module in ('app', 'gecko'):
            gradle = (ROOT / module / 'build.gradle.kts').read_text()
            self.assertRegex(gradle, r'applicationId\s*=\s*"com\.aayoutube\.app"')
        validation = (ROOT / '.github/workflows/validate-pr.yml').read_text()
        self.assertIn(':app:testDebugUnitTest', validation)
        self.assertIn(':gecko:testDebugUnitTest', validation)
        self.assertIn('releaseSource = WebViewReleaseSource()', (ROOT / 'app/src/main/java/com/aayoutube/app/LiveUpdater.kt').read_text())
        self.assertIn('releaseSource=GeckoReleaseSource()', (ROOT / 'gecko/src/main/java/com/aayoutube/app/GeckoUpdater.kt').read_text())
        self.assertEqual(build.count('verify_apk_edition.py'), 2)
        self.assertIn("cancel-in-progress: "+chr(36)+"{{ github.event_name == 'pull_request' }}", build)
        retention = (ROOT / '.github/workflows/apk-retention.yml').read_text()
        self.assertIn('adb|shizuku|gecko', retention)
        self.assertIn("'stable:gecko'", retention)
        self.assertIn("'experimental:gecko'", retention)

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
