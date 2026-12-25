"""Tests for the authenticated release package. Needs openssl."""
import importlib.util, io, os, pathlib, subprocess, sys, tempfile, unittest, zipfile

SCRIPT = pathlib.Path(__file__).resolve().parent.parent / "package-release.py"
spec = importlib.util.spec_from_file_location("package_release", SCRIPT)
pkg = importlib.util.module_from_spec(spec)
spec.loader.exec_module(pkg)

KEY = "k" * 64


class PackageTest(unittest.TestCase):
    def setUp(self):
        os.environ["SPENDZA_ARTIFACT_KEY"] = KEY
        self.sealed = pkg.seal(b"release contents " * 100)

    def rejected(self, data):
        with self.assertRaises(SystemExit) as caught:
            pkg.unseal(data)
        self.assertIn("failed authentication", str(caught.exception))

    def flipped(self, index):
        data = bytearray(self.sealed)
        data[index] ^= 1
        return bytes(data)

    def test_valid(self):
        self.assertEqual(pkg.unseal(self.sealed), b"release contents " * 100)

    def test_tampered(self):
        for index in (0, 13, 40, -33, -1):
            self.rejected(self.flipped(index))

    def test_corrupted(self):
        for data in (b"", self.sealed[:50], self.sealed[:-1], self.sealed + b"\0", self.sealed[4:-32]):
            self.rejected(data)

    def test_wrong_key(self):
        os.environ["SPENDZA_ARTIFACT_KEY"] = "w" * 64
        self.rejected(self.sealed)

    def test_short_key_refused(self):
        os.environ["SPENDZA_ARTIFACT_KEY"] = "short"
        with self.assertRaises(SystemExit):
            pkg.seal(b"x")

    def test_command_line(self):
        with tempfile.TemporaryDirectory() as d:
            d = pathlib.Path(d)
            for name in ("a.apk", "a.aab", "signer.jar"):
                (d / name).write_bytes(name.encode())
            run = lambda *a: subprocess.run([sys.executable, str(SCRIPT), *map(str, a)], capture_output=True)
            self.assertEqual(run(d / "a.apk", d / "a.aab", d / "signer.jar", d / "r.enc").returncode, 0)
            self.assertEqual(run("--open", d / "r.enc", d / "r.zip").returncode, 0)
            with zipfile.ZipFile(io.BytesIO((d / "r.zip").read_bytes())) as z:
                self.assertEqual(z.read("Spendza-release.apk"), b"a.apk")
                self.assertEqual(z.read("Spendza-release.aab"), b"a.aab")
            (d / "r.enc").write_bytes((d / "r.enc").read_bytes()[:-1])
            self.assertNotEqual(run("--open", d / "r.enc", d / "bad.zip").returncode, 0)
            self.assertFalse((d / "bad.zip").exists())


if __name__ == "__main__":
    unittest.main(verbosity=2)
