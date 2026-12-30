#!/usr/bin/env python3
"""Sign a local Yine release and create the public update index. Does not publish anything."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
BUILD = ROOT / "app/build/outputs/apk/release"
KEYS = ROOT / ".local-tools/signing"
CERT = "91fb6d6411e4b5214d96598c7fc8358f0e445298ee08f752050006b70fa7da7e"
ABIS = ["arm64-v8a", "armeabi-v7a", "x86_64"]


def check(value, message):
    if not value:
        raise SystemExit(message)


def run(*args):
    return subprocess.run(args, check=True, stdout=subprocess.PIPE, text=True).stdout


def package():
    gradle = (ROOT / "app/build.gradle.kts").read_text()
    version = re.search(r'versionName\s*=\s*"([0-9]+\.[0-9]+\.[0-9]+)"', gradle).group(1)
    code = int(re.search(r'versionCode\s*=\s*(\d+)', gradle).group(1))
    check(all(str(int(v)) == v and len(v) <= 7 for v in version.split(".")), "需要三段数字版本号")
    info = json.loads((BUILD / "output-metadata.json").read_text())
    check(info["applicationId"] == "org.yine.browser" and info["variantName"] == "release", "包名或构建类型不正确")
    check(len(info["elements"]) == len(ABIS), "需要三种架构的发布版")
    key = Path(os.getenv("YINE_SIGNING_KEY", KEYS / "preview.p12"))
    password = Path(os.getenv("YINE_SIGNING_PASS_FILE", KEYS / "preview.pass"))
    check(key.is_file() and password.is_file(), "请提供已有的本地签名文件和密码文件。不要更换密钥。")
    output = ROOT / "out" / version
    check(not output.exists(), "输出目录已存在，请先核对版本号并保留已发布的文件")
    output.parent.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent) as staging:
        directory = Path(staging)
        checksums = []
        for abi in ABIS:
            source = BUILD / f"app-{abi}-release-unsigned.apk"
            check(any(a["outputFile"] == source.name and a["versionName"] == version and a["versionCode"] == code
                      for a in info["elements"]), "构建输出与版本号不一致，请重新构建")
            apk = directory / f"Yine-{version}-{abi}.apk"
            run("apksigner", "sign", "--ks", key, "--ks-key-alias", "yine-preview",
                "--ks-pass", f"file:{password}", "--v4-signing-enabled", "false", "--out", apk, source)
            verified = run("apksigner", "verify", "--verbose", "--print-certs", apk)
            check(f"Signer #1 certificate SHA-256 digest: {CERT}" in verified and "Number of signers: 1" in verified,
                  "签名与已发布的伊涅不一致")
            for scheme in (2, 3):
                check(re.search(fr"Verified using v{scheme} scheme [^\n]+: true", verified), "签名方式不符合要求")
            run("zipalign", "-c", "-P", "16", "4", apk)
            details = run("aapt2", "dump", "badging", apk)
            check(f"package: name='org.yine.browser' versionCode='{code}' versionName='{version}'" in details
                  and f"native-code: '{abi}'" in details and "application-debuggable" not in details,
                  "安装包架构、版本号或发布类型不正确")
            check(apk.stat().st_size <= 384 * 1024 * 1024, "安装包超过更新上限")
            with apk.open("rb") as stream:
                digest = hashlib.sha256()
                for block in iter(lambda: stream.read(1024 * 1024), b""):
                    digest.update(block)
            checksums.append(f"{digest.hexdigest()}  {apk.name}\n")
            print(apk.name, "签名、架构和对齐检查通过")
        manifest = directory / "SHA256SUMS"
        manifest.write_text("".join(checksums), encoding="ascii")
        signature = run("java", ROOT / "tools/SignUpdate.java", key, password, manifest)
        check(signature.startswith("# Yine-RSA-v1 "), "更新清单签名失败")
        with manifest.open("a", encoding="ascii") as stream:
            stream.write(signature)
        directory.rename(output)
    print(f"请将 {output} 下的三个 APK 和 SHA256SUMS 一起上传到 v{version} 正式版。")


if __name__ == "__main__":
    package()
