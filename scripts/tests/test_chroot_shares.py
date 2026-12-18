"""Exercise the real chrootctl functions with fake mounts, never su or a real bind."""
import io
import os
from pathlib import Path
import shutil
import subprocess
import tarfile
import tempfile
import unittest

CONTROL = Path(__file__).resolve().parents[2] / "app/src/main/assets/chroot/chrootctl.sh"
SOURCE = CONTROL.read_text()
SHELLS = [s for s in ("dash", "bash", os.getenv("MKSH", "mksh")) if shutil.which(s)]


def function(name):
    start = SOURCE.index(name + "() {")
    end = SOURCE.index("\n}", start) + 2
    return SOURCE[start:end]


# Only function definitions are imported. In particular, never run the root command dispatcher.
COMMON = (SOURCE[SOURCE.index("plain()"):SOURCE.index("# a rootfs path:")] +
          function("read_conf") + "\n" + function("safe_target") + "\n" +
          SOURCE[SOURCE.index("sdcard_bind()"):SOURCE.index("do_mounts()")] +
          function("backup_tar") + r"""
die() { echo "$*" >&2; exit 1; }
is_mp() { return 1; }
fake_mount() {
    printf 'mount' >> "$LOG"
    printf ' <%s>' "$@" >> "$LOG"
    printf '\n' >> "$LOG"
    [ "$2" != remount,bind,ro ] || [ "$FAIL_RO" != 1 ]
}
fake_umount() { printf 'detach <%s>\n' "$2" >> "$LOG"; }
MOUNT=fake_mount
UMOUNT=fake_umount
CLEAN=0
read_conf
""")


class ShareTest(unittest.TestCase):
    def test_passive_exec_leaves_tmp_mode_and_shell_preferences_alone(self):
        source = function("write_exec_file") + r"""
die() { exit 3; }
chown() { :; }
sq() { echo xterm; }
b64d() { echo 'echo inspected'; }
CMD=exec-running
RUN_B64=test
write_exec_file 1000 1000
"""
        for shell in SHELLS:
            with self.subTest(shell=shell), tempfile.TemporaryDirectory() as work:
                root = Path(work)
                meta = root / ".antigem"
                meta.mkdir()
                (root / "tmp").mkdir(mode=0o700)
                name = subprocess.check_output([shell, "-c", source], text=True,
                                               env=dict(ROOT=work, META=str(meta)), timeout=5).strip()
                script = (root / name.lstrip("/")).read_text()
                self.assertIn("echo inspected", script)
                self.assertNotIn("dircolors", script)
                self.assertFalse(list(meta.iterdir()))
                self.assertEqual((root / "tmp").stat().st_mode & 0o7777, 0o700)

    def test_passive_probes_never_mount_a_stopped_chroot(self):
        source = function("ns_prefix") + "\n" + function("cmd_exec") + r"""
die() { exit 3; }
read_conf() { :; }
holder_pid() { return 1; }
mounts_quick() { :; }
start_mounts() { exit 77; }
write_exec_file() { exit 78; }
CMD=exec-running
AS_ROOT=1
cmd_exec
"""
        for shell in SHELLS:
            for mode in ("private", "global"):
                with self.subTest(shell=shell, mode=mode):
                    result = subprocess.run([shell, '-c', source], env=dict(NS_MODE=mode), timeout=5)
                    self.assertEqual(1 if mode == "private" else 3, result.returncode)

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.work = Path(self.temp.name)
        self.root = self.work / 'ubuntu'
        self.root.mkdir()
        self.photos = self.work / 'Photos [2024] = fun'
        self.photos.mkdir()
        (self.work / 'Photos 2 = fun').mkdir()
        self.other = self.work / 'Work'
        self.other.mkdir()
        self.log = self.work / 'mounts'
        self.conf = self.work / 'test.conf'
        self.binds = f'{self.photos}/|/home/me/photos/|ro;{self.other}|/home/me/photos/work|rw'

    def run_ctl(self, shell, command, binds, fail_ro=False):
        self.log.write_text('')
        self.conf.write_text(f'SDCARD=1\nSDCARD_RO=1\nSTORAGE=1\nBINDS={binds}\n')
        p = subprocess.run([shell, '-c', COMMON + '\n' + command], cwd=self.work,
                           env=dict(PATH=os.environ['PATH'], CONF=str(self.conf), ROOT=str(self.root),
                                    BASE_DIR=str(self.work), LOG=str(self.log), FAIL_RO=str(int(fail_ro))),
                           capture_output=True, timeout=10)
        self.assertEqual(p.returncode, 0, p.stderr.decode())
        return p.stdout

    def test_literal_names_order_bad_entries_and_read_only(self):
        invalid = [f'{self.other}|/etc/bad|rw', f'{self.other}|/sdcard/bad|rw',
                   f'{self.other}|/home/../escape|rw', f'{self.other}|/home/bad|bad',
                   f'{self.other}|/home/bad|ro|rw', f'{self.other}|/home/bad', 'malformed',
                   f'{self.other}|//etc/bad|rw', f'{self.other}|/home/linked|rw']
        (self.root / 'home').mkdir()
        (self.root / 'home' / 'linked').symlink_to(self.other, target_is_directory=True)
        for shell in SHELLS:
            with self.subTest(shell=shell):
                self.run_ctl(shell, 'for_each_bind mount_shared_folder',
                             self.binds.replace(';', ';' + ';'.join(invalid) + ';'))
                dest = self.root / 'home/me/photos'
                self.assertEqual(self.log.read_text().splitlines(), [
                    f'mount <--rbind> <{self.photos}> <{dest}>',
                    f'mount <--make-rslave> <{dest}>',
                    f'mount <-o> <remount,bind,ro> <{dest}>',
                    f'mount <--rbind> <{self.other}> <{dest}/work>',
                    f'mount <--make-rslave> <{dest}/work>',
                ])

    def test_archive_excludes_contents_preserves_mount_points_and_siblings(self):
        for folder in ('photos/work', 'photos2', 'unavailable'):
            d = self.root / 'home/me' / folder
            d.mkdir(parents=True)
            (d / 'data').write_text('sample')
        (self.root / 'home/me/photos/data').write_text('sample')
        for shell in SHELLS:
            with self.subTest(shell=shell):
                raw = self.run_ctl(shell, 'backup_tar',
                                   self.binds + ';/not/here|/home/me/unavailable|rw')
                with tarfile.open(fileobj=io.BytesIO(raw)) as archive:
                    names = archive.getnames()
                    self.assertIn('./home/me/photos', names)
                    self.assertIn('./home/me/photos2/data', names)
                    self.assertNotIn('./home/me/unavailable/data', names)
                    self.assertFalse(any(n.startswith('./home/me/photos/') for n in names))

    def test_failed_ro_bind_detaches_only_new_mount_and_keeps_other_shares(self):
        for shell in SHELLS:
            with self.subTest(shell=shell):
                self.run_ctl(shell, 'for_each_bind mount_shared_folder',
                             f'{self.photos}|/home/me/photos|ro;{self.other}|/mnt/work|rw', fail_ro=True)
                lines = self.log.read_text()
                self.assertIn(f'detach <{self.root}/home/me/photos>', lines)
                self.assertIn(f'<{self.root}/mnt/work>', lines)
                self.assertEqual(lines.count('detach'), 1)
                self.run_ctl(shell, 'sdcard_source() { echo /mock/phone; }; sdcard_bind', '', fail_ro=True)
                self.assertIn(f'detach <{self.root}/sdcard>', self.log.read_text())

    def test_no_entries_and_original_report(self):
        for shell in SHELLS:
            with self.subTest(shell=shell):
                self.assertEqual(self.run_ctl(shell, 'for_each_bind exclude_shared_folder', ''), b'')
                result = self.run_ctl(shell, 'for_each_bind exclude_shared_folder',
                                      '/storage/emulated/0/AntiGem|/home/ubuntu/AntiGem|rw')
                self.assertEqual(result, b'./home/ubuntu/AntiGem/*\n')


if __name__ == '__main__':
    unittest.main()
