"""Exercise draft publication offline. No credentials, APK builds or network required."""
import hashlib
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "gitea"))
import publish


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        quiet = patch("sys.stdout", new_callable=io.StringIO)
        quiet.start()
        self.addCleanup(quiet.stop)
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        for variant in ["debug", "release"]:
            for name in ("AntiGem-7-{}.apk", "Termux-X11-7-{}.apk", "termux-x11-7-{}.deb"):
                (self.root / name.format(variant + "-arm64")).write_bytes(b"test bytes")

    def test_both_requires_every_file_before_drafting(self):
        (self.root / "termux-x11-7-release-arm64.deb").unlink()
        with self.assertRaises(ValueError):
            publish.files_for(self.root, "7", ["debug", "release"])
        self.assertFalse((self.root / "SHA256SUMS").exists())

    def test_only_selected_files_and_hashes(self):
        (self.root / "private.jks").write_bytes(b"excluded")
        files = publish.files_for(self.root, "7", ["debug"])
        self.assertEqual(len(files), 4)
        checksums = files[-1].read_text()
        self.assertNotIn("release", checksums)
        self.assertNotIn("private", checksums)
        self.assertEqual(checksums.count(hashlib.sha256(b"test bytes").hexdigest()), 3)

    @patch.object(publish, "request")
    def test_incomplete_upload_is_never_published(self, request):
        files = publish.files_for(self.root, "7", ["release"])
        request.side_effect = [{"id": 13, "tag_name": "dev", "draft": True},
                               {"name": files[0].name, "size": 1}]
        with self.assertRaises(ValueError):
            publish.publish("dev", "sha", "title", "", files)
        self.assertEqual([call.args[0] for call in request.call_args_list], ["POST", "POST"])

    @patch.dict("os.environ", SERVER="https://test.invalid/git", REPO="fork/app", API_TOKEN="dummy")
    @patch.object(publish.http.client, "HTTPSConnection")
    def test_multipart_and_publish_order(self, connection):
        files = publish.files_for(self.root, "7", ["debug", "release"])
        calls = []

        def send(method, url, body, headers):
            calls.append(method)
            if "/assets?" in url:
                file = files[len(calls) - 2]
                raw = b"".join(body)
                self.assertEqual(len(raw), int(headers["Content-Length"]))
                self.assertIn(b'name="attachment"', raw)
                self.assertIn(file.read_bytes(), raw)
                self.assertTrue(url.endswith("?name=" + file.name))
                result = {"name": file.name, "size": file.stat().st_size}
            else:
                result = json.loads(body)
                self.assertEqual(result["draft"], len(calls) == 1)
                self.assertTrue(url.startswith("/git/api/v1/repos/fork/app/releases"))
                result["id"] = 13
            response = io.BytesIO(json.dumps(result).encode())
            response.status = 201 if method == "POST" else 200
            connection.return_value.getresponse.return_value = response

        connection.return_value.request.side_effect = send
        publish.publish("dev", "sha", "title", "", files)
        self.assertEqual(calls, ["POST"] * 8 + ["PATCH"])


if __name__ == "__main__":
    unittest.main()
