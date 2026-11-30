"""Private launcher/cache checks using synthetic executables; no GUI or real JVM."""
import json
from pathlib import Path
import shutil
import subprocess
import sys
import unittest

from native_fixture import Fixture

ROOT = Path(__file__).resolve().parents[1]
HELPER = ROOT / 'scripts/shed-cds.sh'


@unittest.skipUnless(sys.platform.startswith('linux'), 'Automatic class caching is Linux-only')
class StartupCacheTest(unittest.TestCase):
    def setUp(self):
        self.fixture = Fixture()
        self.addCleanup(self.fixture.close)
        self.fixture.validate()
        self.env = dict(self.fixture.env, PATH='/usr/bin:/bin')
        self.java = self.fixture.run_root / 'java space/bin/java'
        self.java.parent.mkdir(parents=True)
        self.java.write_text('#!' + sys.executable + '\n'
                             'import json,os,sys\n'
                             'from pathlib import Path\n'
                             'if "-version" in sys.argv: print(\'openjdk version "21.0.9"\')\n'
                             'else:\n'
                             ' Path(os.environ["CAPTURE"]).write_text(json.dumps(sys.argv[1:]))\n'
                             ' Path(os.environ["CAPTURE"]+".env").write_text(os.environ.get("_JAVA_AWT_WM_NONREPARENTING","unset"))\n')
        self.java.chmod(0o700)
        self.jar = self.fixture.run_root / 'app space/shed.jar'
        self.jar.parent.mkdir()
        self.jar.write_bytes(b'synthetic jar')
        self.cache = Path(self.env['XDG_CACHE_HOME']) / 'shed/cds'

    def helper(self, **overrides):
        return subprocess.run([str(HELPER), str(self.java), str(self.jar)], env=dict(self.env, **overrides),
                              capture_output=True, text=True, timeout=5)

    def test_private_lazy_cache_reuse_and_build_invalidation(self):
        first = self.helper()
        self.assertEqual(first.returncode, 0, first.stderr)
        archive = Path(first.stdout.strip())
        self.assertEqual(archive.parent, self.cache)
        self.assertFalse(archive.exists())
        self.assertEqual(self.cache.stat().st_mode & 0o777, 0o700)
        archive.write_bytes(b'completed synthetic archive')
        self.assertEqual(self.helper().stdout.strip(), str(archive))
        self.jar.write_bytes(b'changed synthetic jar')
        self.assertNotEqual(self.helper().stdout.strip(), str(archive))

    def test_concurrent_first_launches_choose_distinct_archives(self):
        first = self.helper()
        second = self.helper()
        self.assertEqual(first.returncode, 0)
        self.assertEqual(second.returncode, 0)
        self.assertNotEqual(first.stdout, second.stdout)

    def test_shared_symlink_and_relative_caches_are_rejected(self):
        self.cache.mkdir(parents=True, mode=0o777)
        self.cache.chmod(0o777)
        self.assertNotEqual(self.helper().returncode, 0)
        self.cache.rmdir()
        other = self.fixture.run_root / 'other'
        other.mkdir()
        self.cache.symlink_to(other)
        self.assertNotEqual(self.helper().returncode, 0)
        self.assertNotEqual(self.helper(XDG_CACHE_HOME='relative').returncode, 0)
        self.assertEqual(list(other.iterdir()), [])

    def test_symlink_archive_is_not_reused_and_java_change_invalidates_key(self):
        first = Path(self.helper().stdout.strip())
        external = self.fixture.run_root / 'unrelated-archive'
        external.write_bytes(b'unrelated')
        first.symlink_to(external)
        self.assertNotEqual(self.helper().stdout.strip(), str(first))
        first.unlink()
        first.write_bytes(b'completed archive')
        self.java.write_text(self.java.read_text() + '\n# changed runtime\n')
        self.assertNotEqual(self.helper().stdout.strip(), str(first))

    def test_retention_only_removes_eligible_archive_names(self):
        self.cache.mkdir(parents=True, mode=0o700)
        for index in range(10):
            (self.cache / f'{index}-100-200.jsa').write_bytes(b'old archive')
        unrelated = self.cache / 'keep-me.jsa'
        unrelated.write_bytes(b'unrelated')
        self.assertEqual(self.helper().returncode, 0)
        self.assertEqual(len(list(self.cache.glob('[0-9]*.jsa'))), 3)
        self.assertTrue(unrelated.exists())

    def launch(self, arguments=(), installed=False, **overrides):
        launcher = ROOT / 'scripts/shed'
        if installed:
            bin_dir = self.fixture.run_root / 'prefix/bin'
            lib_dir = self.fixture.run_root / 'prefix/lib/shed'
            bin_dir.mkdir(parents=True)
            lib_dir.mkdir(parents=True)
            for source, destination in [(launcher, bin_dir / 'shed'),
                                        (ROOT / 'scripts/resolve-toolchain.sh', lib_dir / 'resolve-toolchain.sh'),
                                        (HELPER, lib_dir / 'shed-cds.sh')]:
                shutil.copy2(source, destination)
            launcher = bin_dir / 'shed'
        capture = self.fixture.run_root / 'argv.json'
        env = dict(self.env, JAVA=str(self.java), SHED_JAR=str(self.jar), CAPTURE=str(capture), **overrides)
        result = subprocess.run([str(launcher), *arguments], env=env, capture_output=True, text=True, timeout=5)
        self.assertEqual(result.returncode, 0, result.stderr)
        return json.loads(capture.read_text())

    def test_source_and_installed_launcher_preserve_arguments_and_profile(self):
        args = ['file with spaces.txt', 'literal $value; suffix']
        for installed in [False, True]:
            argv = self.launch(args, installed, SHED_STARTUP_PROFILE='1')
            self.assertIn('-Xshare:auto', argv)
            self.assertIn('-XX:+AutoCreateSharedArchive', argv)
            self.assertIn('-Dshed.startup.profile=true', argv)
            self.assertEqual(argv[-3:], [str(self.jar), *args])

    def test_disable_and_cli_modes_skip_cache(self):
        self.assertNotIn('-Xshare:auto', self.launch(SHED_CDS='0'))
        for command in ['ctl', 'delegate', 'visualize', '--workspace-api', '--help']:
            self.assertNotIn('-Xshare:auto', self.launch([command]))
        self.assertFalse(self.cache.exists())

    def test_wayland_launcher_sets_awt_compatibility_and_respects_overrides(self):
        capture = self.fixture.run_root / 'argv.json.env'
        self.launch(SHED_CDS='0')
        self.assertEqual(capture.read_text(), 'unset')
        self.launch(SHED_CDS='0', WAYLAND_DISPLAY='fixture-wayland')
        self.assertEqual(capture.read_text(), '1')
        self.launch(SHED_CDS='0', XDG_SESSION_TYPE='wayland', _JAVA_AWT_WM_NONREPARENTING='0')
        self.assertEqual(capture.read_text(), '0')

    def test_unavailable_cache_falls_back_and_explicit_archive_is_supported(self):
        self.assertNotIn('-Xshare:auto', self.launch(XDG_CACHE_HOME='relative'))
        archive = self.fixture.run_root / 'manual archive.jsa'
        archive.write_bytes(b'fixture')
        self.assertIn(f'-XX:SharedArchiveFile={archive}', self.launch(SHED_CDS_ARCHIVE=str(archive)))

    def test_java_21_without_hotspot_archive_flags_keeps_plain_startup(self):
        self.java.write_text(self.java.read_text().replace('if "-version"',
                             'if "-XX:+AutoCreateSharedArchive" in sys.argv: sys.exit(1)\nif "-version"'))
        self.assertNotIn('-Xshare:auto', self.launch())
        self.assertFalse(list(self.cache.glob('*.supported')))


if __name__ == '__main__':
    unittest.main()
