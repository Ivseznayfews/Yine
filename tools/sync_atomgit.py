#!/usr/bin/env python3
"""Mirror Yine's latest signed GitHub release without access to the signing key."""
import argparse
import base64
import hashlib
from http.client import HTTPException
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import time
from urllib.error import HTTPError
from urllib.parse import urlencode, urlsplit
from urllib.request import build_opener, HTTPRedirectHandler, Request

REPO = "Ivseznayfews/Yine"
API = f"https://api.atomgit.com/api/v5/repos/{REPO}/releases"
DIRECT = f"https://atomgit.com/{REPO}/releases/download/latest/SHA256SUMS"
PROJECT_ID = "11723857"
PUBLIC_KEY = Path(__file__).with_name("yine-release.pub")
ABIS = ("arm64-v8a", "armeabi-v7a", "x86_64")
INDEX = "SHA256SUMS"
SIGNATURE = "# Yine-RSA-v1 "
NUMBER = r"(?:0|[1-9][0-9]{0,6})"


class SyncError(Exception):
    pass


class UnconfirmedWrite(SyncError):
    """A request may have reached AtomGit. Check its result without replaying it."""


def require(ok, message):
    if not ok:
        raise SyncError(message)


def version(tag):
    require(isinstance(tag, str) and re.fullmatch(rf"v{NUMBER}\.{NUMBER}\.{NUMBER}", tag),
            "正式版标签应为 v 加三段数字，例如 v0.6.4")
    return tuple(int(n) for n in tag[1:].split("."))


def github_latest():
    data = subprocess.check_output(["gh", "api", f"repos/{REPO}/releases/latest"])
    release = json.loads(data)
    require(release.get("draft") is False and release.get("prerelease") is False,
            "跳过草稿和预发布版")
    version(release["tag_name"])
    return release


def release_for_event(tag):
    """Wait for the latest endpoint to catch up, without mirroring a different tag."""
    if not tag:
        return github_latest()
    wanted = version(tag)
    for delay in (0, 2, 5, 10, 20, 30):
        if delay:
            time.sleep(delay)
        release = github_latest()
        actual = version(release["tag_name"])
        if actual == wanted:
            return release
        if actual > wanted:
            print("GitHub 已有更新的正式版，跳过旧发布事件")
            return None
        print("等待 GitHub 最新正式版更新为", tag)
    raise SyncError(f"GitHub 最新正式版仍早于 {tag}，请检查是否已设为最新版，再重新运行同步")


def assets_for(release):
    """Only copy known release artifacts. Publish the signed index last."""
    tag = release["tag_name"]
    version(tag)
    names = [f"Yine-{tag[1:]}-{abi}.apk" for abi in ABIS]
    archive = f"Yine-{tag[1:]}-source.zip"
    assets = release["assets"]
    if any(a["name"] == archive for a in assets):
        names.append(archive)
    result = {}
    for name in names + [INDEX]:
        matches = [a for a in assets if a["name"] == name]
        require(len(matches) == 1, f"GitHub 附件缺失或重复：{name}")
        asset = matches[0]
        limit = 16384 if name == INDEX else 384 * 1024 * 1024
        require(asset.get("state") == "uploaded" and 0 < asset.get("size", 0) <= limit,
                f"GitHub 附件不完整或大小异常：{name}")
        require(re.fullmatch(r"sha256:[a-f0-9]{64}", asset.get("digest") or ""),
                f"GitHub 缺少 SHA-256 摘要：{name}")
        result[name] = (asset["size"], asset["digest"])
    return result


def verify_files(directory, expected, key=PUBLIC_KEY):
    for name, (size, digest) in expected.items():
        path = directory / name
        require(path.is_file() and not path.is_symlink() and path.stat().st_size == size,
                f"下载文件大小不一致：{name}")
        with path.open("rb") as stream:
            actual = hashlib.file_digest(stream, "sha256").hexdigest()
        require(f"sha256:{actual}" == digest, f"GitHub 附件摘要不一致：{name}")

    lines = (directory / INDEX).read_text("ascii").splitlines()
    rows = sorted(line for line in lines if line.lower().endswith(".apk"))
    wanted = sorted(f"{digest[7:]}  {name}" for name, (_, digest) in expected.items() if name.endswith(".apk"))
    require(rows == wanted and len(rows) == len(ABIS), "签名清单与三个安装包不一致")
    for name, (_, digest) in expected.items():
        if name.endswith(".zip"):
            require([line for line in lines if line.endswith(".zip")] == [f"{digest[7:]}  {name}"],
                    "源码包与清单不一致")
    signatures = [line[len(SIGNATURE):] for line in lines if line.startswith(SIGNATURE)]
    require(len(signatures) == 1 and 0 < len(signatures[0]) <= 2048, "缺失或重复的伊涅清单签名")
    require(len(lines) == len(expected), "签名清单中有多余或缺失的记录")
    message = "Yine Android updates v1\n" + "\n".join(rows) + "\n"
    with tempfile.NamedTemporaryFile() as sig:
        sig.write(base64.b64decode(signatures[0], validate=True))
        sig.flush()
        check = subprocess.run(["openssl", "dgst", "-sha256", "-verify", str(key), "-signature", sig.name],
                               input=message.encode("ascii"), capture_output=True)
    require(check.returncode == 0, "签名无效，已停止同步")


def download(tag, directory, expected):
    args = ["gh", "release", "download", tag, "--repo", REPO, "--dir", str(directory)]
    for name in expected:
        args.extend(["--pattern", name])
    subprocess.run(args, check=True)
    verify_files(directory, expected)


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def public_index_matches(expected):
    """Check the same anonymous latest link used by phones, independent of the API."""
    http = build_opener(NoRedirect)
    url = DIRECT
    size, digest = expected[INDEX]
    for hop in range(2):
        try:
            with http.open(Request(url, headers={"Cache-Control": "no-cache"}), timeout=20) as response:
                data = response.read(size + 1)
                return len(data) == size and "sha256:" + hashlib.sha256(data).hexdigest() == digest
        except HTTPError as error:
            if hop or error.code not in (301, 302, 303, 307, 308):
                return False
            url = error.headers.get("Location", "")
            dest = urlsplit(url)
            require(dest.scheme == "https" and dest.netloc in ("file-cdn.gitcode.com", "file-cdn.gitcode.com:443")
                    and not dest.fragment and re.fullmatch(
                        rf"/{PROJECT_ID}/releases/[A-Za-z0-9_-][A-Za-z0-9_.-]*/SHA256SUMS", dest.path),
                    "国内清单重定向地址与伊涅客户端规则不符")
        except (OSError, HTTPException):
            return False
    return False


def upload_request(ticket, stream, size):
    """The object store receives only signed upload headers, never the AtomGit token."""
    url = ticket["url"]
    target = urlsplit(url)
    require(target.scheme == "https" and target.port in (None, 443) and not target.fragment
            and target.username is None and target.password is None and target.hostname
            and target.hostname.endswith((".myhuaweicloud.com", ".huaweicloud.com", ".gitcode.com", ".atomgit.com")),
            "AtomGit 返回了未认可的附件上传地址")
    headers = {k.lower(): v for k, v in ticket["headers"].items()}
    require(headers.get("content-type") and headers.get("x-obs-callback") and
            headers.get("x-obs-meta-project-id") == PROJECT_ID, "上传凭据不属于伊涅仓库或不完整")
    require(all((k.startswith("x-obs-") or k in ("content-type", "content-md5")) and
                isinstance(v, str) and "\r" not in v and "\n" not in v for k, v in headers.items()),
            "附件上传请求头不符合预期")
    headers["Content-Length"] = str(size)
    return Request(url, data=stream, method="PUT", headers=headers)


class AtomGit:
    def __init__(self, token):
        self.token = token
        self.http = build_opener(NoRedirect)

    def api(self, path, body=None, method="GET", missing=False):
        require(method == "GET" or self.token, "写入 AtomGit 需要 ATOMGIT_TOKEN")
        headers = {"Accept": "application/json", "Cache-Control": "no-cache"}
        if self.token:
            headers["Authorization"] = f"Bearer {self.token}"
        if body is not None:
            headers["Content-Type"] = "application/json"
        request = Request(API + path, method=method, headers=headers,
                          data=None if body is None else json.dumps(body).encode())
        for delay in (2, 5, 0):
            try:
                with self.http.open(request, timeout=45) as response:
                    # All mutations are independently confirmed via the release API.
                    return json.load(response) if method == "GET" else None
            except HTTPError as error:
                if missing and error.code == 404:
                    return None
                if method != "GET" and error.code >= 500:
                    raise UnconfirmedWrite(f"AtomGit 写入响应异常，HTTP {error.code}") from None
                if not delay or method != "GET" or error.code not in (429, 500, 502, 503, 504):
                    raise SyncError(f"AtomGit 接口返回 HTTP {error.code}，请检查授权或稍后重试") from None
            except (OSError, HTTPException):
                if method != "GET":
                    raise UnconfirmedWrite("AtomGit 写入时连接中断") from None
                if not delay:
                    raise SyncError("连接 AtomGit 失败，请稍后重新运行") from None
            time.sleep(delay)

    def get(self, tag):
        return self.api(f"/tags/{tag}", missing=True)

    def latest(self):
        return self.api("/latest?type=latest", missing=True)

    def upload(self, tag, file):
        ticket = self.api(f"/{tag}/upload_url?" + urlencode({"file_name": file.name}))
        with file.open("rb") as stream:
            request = upload_request(ticket, stream, file.stat().st_size)
            try:
                with self.http.open(request, timeout=360) as response:
                    require(response.status in (200, 201, 204), f"未能上传 {file.name}")
            except HTTPError as error:
                if error.code >= 500:
                    raise UnconfirmedWrite(f"上传 {file.name} 时返回 HTTP {error.code}") from None
                raise SyncError(f"上传 {file.name} 时返回 HTTP {error.code}") from None
            except (OSError, HTTPException):
                raise UnconfirmedWrite(f"上传 {file.name} 时网络中断") from None


def pending(remote, tag, expected):
    if remote is None:
        return list(expected)
    require(remote.get("tag_name") == tag, "AtomGit 返回的版本与目标不同")
    missing = []
    for name, info in expected.items():
        matches = [a for a in remote["assets"] if a["name"] == name]
        if not matches:
            missing.append(name)
            continue
        require(len(matches) == 1 and (matches[0].get("size"), matches[0].get("digest")) == info,
                f"AtomGit 同名附件不一致，已停止以免覆盖：{name}")
    return missing


def ensure_current(atom, tag):
    latest = atom.latest()
    if latest is not None:
        require(version(latest["tag_name"]) <= version(tag), "国内仓库已有更新版本，拒绝回退")
    return latest


def send_once(action, *args):
    try:
        action(*args)
    except UnconfirmedWrite as error:
        print(f"{error}，正在核对服务端结果")


def publish(atom, release, directory, expected, check=False):
    tag = release["tag_name"]
    latest = ensure_current(atom, tag)
    current = atom.get(tag)
    todo = pending(current, tag, expected)
    if check:
        if latest and latest["tag_name"] == tag and INDEX not in todo:
            require(public_index_matches(expected), "手机使用的国内公开清单与 GitHub 不一致或暂时不可用")
            print("已验证国内公开清单与 GitHub 一致")
        print("只读检查通过。待同步附件：", ", ".join(todo) or "无")
        return
    info = {"name": release["name"] or tag,
            "body": release.get("body") or f"https://github.com/{REPO}/releases/tag/{tag}"}
    if current is None:
        send_once(atom.api, "", {**info, "tag_name": tag, "release_status": "pre"}, "POST")
        for delay in (0, 2, 4, 8, 16):
            if delay:
                time.sleep(delay)
            current = atom.get(tag)
            if current is not None:
                break
        require(current is not None and current.get("prerelease") is True, "无法确认 AtomGit 预发布状态，请检查后重试")
        todo = pending(current, tag, expected)
    for name in todo:
        print("同步附件", name)
        send_once(atom.upload, tag, directory / name)
        # Wait for the object-store callback. Never issue a blind second PUT.
        for delay in (0, 2, 4, 8, 16):
            if delay:
                time.sleep(delay)
            current = atom.get(tag)
            if name not in pending(current, tag, expected):
                break
        else:
            raise SyncError(f"未能确认附件入库：{name}。请稍后重跑")
    require(not pending(current, tag, expected), "国内附件不完整，停止发布")
    if current.get("release_status") != "latest" or current.get("prerelease") is not False:
        newest = github_latest()
        require(newest["tag_name"] == tag and assets_for(newest) == expected,
                "上传期间 GitHub 最新版本或附件发生变化，停止发布")
        ensure_current(atom, tag)
        send_once(atom.api, f"/{tag}", {**info, "release_status": "latest"}, "PATCH")
    for delay in (0, 3, 8, 15, 30, 60):
        if delay:
            time.sleep(delay)
        latest = atom.latest()
        if (latest and latest["tag_name"] == tag and latest.get("prerelease") is False
                and not pending(latest, tag, expected) and public_index_matches(expected)):
            print(f"国内版本和所有附件已核对：https://atomgit.com/{REPO}/releases/{tag}")
            return
    raise SyncError("未能确认国内最新版或公开清单，请稍后重跑检查")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="验证 GitHub 附件与 AtomGit 状态，不写入")
    parser.add_argument("--tag", default="", help="仅在当前最新版仍为此标签时运行")
    args = parser.parse_args()
    token = os.environ.pop("ATOMGIT_TOKEN", "").strip()
    require(args.check or token, "未配置 ATOMGIT_TOKEN。请在 GitHub 的 Actions secrets 中添加，随后手动运行同步。")
    release = release_for_event(args.tag)
    if release is None:
        return
    tag = release["tag_name"]
    expected = assets_for(release)
    with tempfile.TemporaryDirectory(prefix="yine-release-") as tmp:
        print("下载并校验 GitHub 正式版", tag)
        download(tag, Path(tmp), expected)
        publish(AtomGit("" if args.check else token), release, Path(tmp), expected, args.check)


if __name__ == "__main__":
    try:
        main()
    except SyncError as error:
        sys.exit(f"同步未完成。{error}")
    except (OSError, ValueError, KeyError, TypeError, subprocess.CalledProcessError):
        sys.exit("同步未完成。请检查 GitHub 附件、网络状态和接口格式。")
