"""Offline checks for the release workflow. No accounts or production keys needed."""
import base64
from copy import deepcopy
import hashlib
import io
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch
from urllib.error import HTTPError

import sync_atomgit as sync


TAG = "v0.6.4"


def asset(name, data):
    return {"name": name, "size": len(data), "state": "uploaded",
            "digest": "sha256:" + hashlib.sha256(data).hexdigest()}


def release():
    names = [f"Yine-0.6.4-{abi}.apk" for abi in sync.ABIS] + ["Yine-0.6.4-source.zip", sync.INDEX]
    return {"name": "伊涅", "body": "更新说明", "tag_name": TAG,
            "assets": [asset(name, name.encode()) for name in names]}


class FakeAtom:
    def __init__(self, source):
        self.source = source
        self.current = None
        self.live = {"tag_name": "v0.6.3"}
        self.writes = []

    def latest(self):
        return deepcopy(self.live)

    def get(self, tag):
        assert tag == TAG
        return deepcopy(self.current)

    def api(self, path, body, method):
        self.writes.append(method)
        if method == "POST":
            assert self.current is None and not path and body["release_status"] == "pre"
            self.current = dict(body, prerelease=True, assets=[])
        else:
            assert method == "PATCH" and path == "/" + TAG and body["release_status"] == "latest"
            self.current.update(body, prerelease=False)
            self.live = self.current

    def upload(self, tag, file):
        assert tag == TAG
        self.writes.append(file.name)
        self.current["assets"].append(next(a.copy() for a in self.source["assets"] if a["name"] == file.name))


class MirrorTest(unittest.TestCase):
    def setUp(self):
        self.source = release()
        self.expected = sync.assets_for(self.source)
        self.atom = FakeAtom(self.source)
        self.enterContext(patch.object(sync, "github_latest", return_value=self.source))
        self.direct = self.enterContext(patch.object(sync, "public_index_matches", return_value=True))
        self.enterContext(patch.object(sync.time, "sleep"))
        self.enterContext(patch("builtins.print"))

    def publish(self, check=False):
        sync.publish(self.atom, self.source, Path("."), self.expected, check)

    def test_delayed_latest_waits_for_the_exact_published_tag(self):
        older = {"tag_name": "v0.6.3"}
        with patch.object(sync, "github_latest", side_effect=[older, older, self.source]) as latest:
            self.assertEqual(self.source, sync.release_for_event(TAG))
            self.assertEqual(3, latest.call_count)
        with patch.object(sync, "github_latest", return_value=older) as latest:
            with self.assertRaisesRegex(sync.SyncError, "设为最新版"):
                sync.release_for_event(TAG)
            self.assertEqual(6, latest.call_count)
        self.assertEqual([], self.atom.writes)

    def test_superseded_event_is_skipped_and_manual_run_uses_latest(self):
        with patch.object(sync, "github_latest", return_value=self.source) as latest:
            self.assertIsNone(sync.release_for_event("v0.6.3"))
            self.assertEqual(self.source, sync.release_for_event(""))
            self.assertEqual(2, latest.call_count)
        with self.assertRaises(sync.SyncError):
            sync.release_for_event("v0.6.4-rc1")

    def test_lost_responses_do_not_repeat_confirmed_mutations(self):
        def disconnect_after(action):
            def send(*args):
                action(*args)
                raise sync.UnconfirmedWrite("response lost")
            return send
        self.atom.api = disconnect_after(self.atom.api)
        self.atom.upload = disconnect_after(self.atom.upload)
        self.publish()
        self.assertEqual(["POST", *self.expected, "PATCH"], self.atom.writes)
        self.assertEqual(TAG, self.atom.live["tag_name"])

    def test_delayed_prerelease_is_not_created_twice(self):
        get = self.atom.get
        seen = 0

        def delayed(tag):
            nonlocal seen
            seen += 1
            return None if seen < 4 else get(tag)

        with patch.object(self.atom, "get", side_effect=delayed):
            self.publish()
        self.assertEqual(["POST", *self.expected, "PATCH"], self.atom.writes)

    def test_unconfirmed_upload_without_callback_does_not_publish_or_retry(self):
        with patch.object(self.atom, "upload", side_effect=sync.UnconfirmedWrite("timeout")) as put:
            with self.assertRaisesRegex(sync.SyncError, "入库"):
                self.publish()
            put.assert_called_once()
        self.assertEqual(["POST"], self.atom.writes)
        self.assertEqual("v0.6.3", self.atom.live["tag_name"])

    def test_stage_before_upload_index_last_promote_once(self):
        self.publish()
        self.assertEqual(["POST", *self.expected, "PATCH"], self.atom.writes)
        self.assertEqual(sync.INDEX, self.atom.writes[-2])
        self.assertEqual(self.source["body"], self.atom.live["body"])
        self.atom.writes.clear()
        self.publish()
        self.assertEqual([], self.atom.writes)

    def test_interrupted_upload_resumes_without_replacing_existing_files(self):
        with patch.object(self.atom, "upload", side_effect=sync.SyncError("interrupted")):
            with self.assertRaises(sync.SyncError):
                self.publish()
        self.assertEqual("v0.6.3", self.atom.live["tag_name"])
        self.atom.upload(TAG, Path(next(iter(self.expected))))
        self.publish()
        self.assertEqual(["POST", *self.expected, "PATCH"], self.atom.writes)

    def test_no_second_upload_when_callback_is_late(self):
        with patch.object(self.atom, "upload") as upload, self.assertRaisesRegex(sync.SyncError, "入库"):
            self.publish()
        upload.assert_called_once()
        self.assertEqual(["POST"], self.atom.writes)
        self.assertEqual("v0.6.3", self.atom.live["tag_name"])

    def test_read_only_never_writes(self):
        self.publish(check=True)
        self.assertEqual([], self.atom.writes)
        self.publish()
        self.atom.writes.clear()
        self.direct.return_value = False
        with self.assertRaisesRegex(sync.SyncError, "公开清单"):
            self.publish(check=True)
        self.assertEqual([], self.atom.writes)

    def test_mismatched_files_and_newer_releases_are_never_overwritten(self):
        self.publish()
        self.atom.writes.clear()
        self.atom.current["assets"][0]["digest"] = "sha256:" + "0" * 64
        with self.assertRaisesRegex(sync.SyncError, "同名附件"):
            self.publish()
        self.atom.live["tag_name"] = "v0.6.10"
        with self.assertRaisesRegex(sync.SyncError, "回退"):
            self.publish()
        self.assertEqual([], self.atom.writes)

    def test_edited_or_superseded_github_release_is_not_promoted(self):
        modified = deepcopy(self.source)
        modified["assets"][0]["size"] += 1
        for latest in (modified, {"tag_name": "v0.6.5"}):
            with patch.object(sync, "github_latest", return_value=latest), self.assertRaises(sync.SyncError):
                self.publish()
        self.assertNotIn("PATCH", self.atom.writes)
        self.assertEqual("v0.6.3", self.atom.live["tag_name"])

    def test_unexpected_names_ignored_and_source_optional(self):
        self.source["assets"].pop(-2)
        self.source["assets"].append(asset("../../other", b"other"))
        expected = sync.assets_for(self.source)
        self.assertEqual(4, len(expected))
        self.assertNotIn("../../other", expected)
        for tag in ["0.6.4", "v0.06.4", "v0.6.4-rc", "../v0.6.4", "v0.6.4\n"]:
            with self.assertRaises(sync.SyncError):
                sync.version(tag)

    def test_reject_incomplete_or_ambiguous_releases(self):
        for change in ({"size": 0}, {"state": "new"}, {"digest": None}, {"name": "different.apk"}):
            source = release()
            source["assets"][0].update(change)
            with self.assertRaises(sync.SyncError):
                sync.assets_for(source)
        self.source["assets"].append(self.source["assets"][0])
        with self.assertRaises(sync.SyncError):
            sync.assets_for(self.source)

    def test_missing_token_blocks_live_run_and_check_never_uses_it(self):
        with patch.dict(os.environ, {}, clear=True), patch("sys.argv", ["sync"]):
            with self.assertRaisesRegex(sync.SyncError, "ATOMGIT_TOKEN"):
                sync.main()
        with patch.dict(os.environ, {"ATOMGIT_TOKEN": "unused"}), patch("sys.argv", ["sync", "--check"]), \
                patch.object(sync, "download") as download, patch.object(sync, "AtomGit") as client:
            client.return_value.latest.return_value = None
            client.return_value.get.return_value = None
            download.side_effect = lambda *_: self.assertNotIn("ATOMGIT_TOKEN", os.environ)
            sync.main()
            client.assert_called_once_with("")
            client.return_value.api.assert_not_called()


class SignatureTest(unittest.TestCase):
    def test_verify_real_signatures_reject_modified_manifest_or_files(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            key, pub = root / "test.key", root / "test.pub"
            subprocess.run(["openssl", "genrsa", "-out", str(key), "2048"], check=True, capture_output=True)
            subprocess.run(["openssl", "pkey", "-in", str(key), "-pubout", "-out", str(pub)], check=True)
            source = release()
            files = source["assets"]
            for info in files[:-1]:
                (root / info["name"]).write_bytes(info["name"].encode())
            rows = sorted(a["digest"][7:] + "  " + a["name"] for a in files[:-2])
            message = "Yine Android updates v1\n" + "\n".join(rows) + "\n"
            signature = subprocess.check_output(["openssl", "dgst", "-sha256", "-sign", str(key)],
                                                input=message.encode())
            lines = rows + [sync.SIGNATURE + base64.b64encode(signature).decode(),
                            files[-2]["digest"][7:] + "  " + files[-2]["name"]]
            index = root / sync.INDEX
            index.write_text("\n".join(lines) + "\n")
            files[-1] = asset(sync.INDEX, index.read_bytes())
            expected = sync.assets_for(source)
            sync.verify_files(root, expected, pub)
            with self.assertRaisesRegex(sync.SyncError, "签名无效"):
                sync.verify_files(root, expected)
            index.write_text("\n".join(lines + [lines[0]]) + "\n")
            files[-1] = asset(sync.INDEX, index.read_bytes())
            with self.assertRaisesRegex(sync.SyncError, "安装包不一致"):
                sync.verify_files(root, sync.assets_for(source), pub)
            (root / files[0]["name"]).write_bytes(b"x" * files[0]["size"])
            with self.assertRaisesRegex(sync.SyncError, "附件摘要不一致"):
                sync.verify_files(root, sync.assets_for(source), pub)


class TransportTest(unittest.TestCase):
    def test_authorization_error_is_final_but_interrupted_write_needs_verification(self):
        for status, kind in ((403, sync.SyncError), (503, sync.UnconfirmedWrite)):
            atom = sync.AtomGit("local-test")
            with patch.object(atom.http, "open", side_effect=HTTPError(sync.API, status, "test", {}, None)) as send:
                with self.assertRaises(sync.SyncError) as exc:
                    atom.api("", {}, "POST")
                self.assertIs(type(exc.exception), kind)
                send.assert_called_once()

    def test_upload_is_scoped_to_project_and_never_receives_api_authorization(self):
        headers = {"x-obs-meta-project-id": sync.PROJECT_ID, "Content-Type": "application/octet-stream",
                   "x-obs-acl": "private", "x-obs-callback": "callback"}
        ticket = {"url": "https://bucket.obs.cn-north-4.myhuaweicloud.com/upload", "headers": headers}
        request = sync.upload_request(ticket, io.BytesIO(b"abc"), 3)
        self.assertEqual("PUT", request.get_method())
        self.assertIsNone(request.get_header("Authorization"))
        self.assertEqual("3", request.get_header("Content-length"))
        for change in ({"url": "https://other.example/upload"}, {"url": "http://obs.myhuaweicloud.com/"},
                       {"headers": dict(headers, Authorization="invalid")},
                       {"headers": {**headers, "x-obs-meta-project-id": "0"}}):
            with self.assertRaises(sync.SyncError):
                sync.upload_request({**ticket, **change}, io.BytesIO(), 3)

    def test_public_index_accepts_only_the_app_cdn_and_matching_hash(self):
        data = b"manifest"
        info = asset(sync.INDEX, data)
        expected = {sync.INDEX: (len(data), info["digest"])}
        def redirect(project):
            loc = f"https://file-cdn.gitcode.com/{project}/releases/id/SHA256SUMS?sig=example"
            return HTTPError(sync.DIRECT, 302, "Found", {"Location": loc}, None)
        with patch.object(sync, "build_opener") as opener:
            request = opener.return_value.open
            request.side_effect = [redirect(sync.PROJECT_ID), io.BytesIO(data)]
            self.assertTrue(sync.public_index_matches(expected))
            request.side_effect = [redirect(sync.PROJECT_ID), io.BytesIO(data + b"x")]
            self.assertFalse(sync.public_index_matches(expected))
            request.side_effect = [redirect("0")]
            with self.assertRaises(sync.SyncError):
                sync.public_index_matches(expected)


if __name__ == "__main__":
    unittest.main()
