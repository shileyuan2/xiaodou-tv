#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
发版脚本：改版本号 → 更新 update.json → 构建 → 打 tag → 推 GitHub

用法：
    python3 scripts/release.py 1.2 "修复语音键在部分机型上失效"

前提：本地已装 Android SDK，且当前目录是仓库根。
"""
import json
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
GRADLE = os.path.join(ROOT, "app", "build.gradle")
UPDATE = os.path.join(ROOT, "update.json")
CHANGELOG = os.path.join(ROOT, "CHANGELOG.md")


def sh(cmd, cwd=ROOT):
    print(f"$ {cmd}")
    subprocess.run(cmd, shell=True, cwd=cwd, check=True)


def main():
    if len(sys.argv) < 2:
        print("用法: python3 scripts/release.py <版本号> [更新说明]")
        sys.exit(1)
    version = sys.argv[1].lstrip("v")
    note = sys.argv[2] if len(sys.argv) > 2 else ""

    with open(GRADLE, "r", encoding="utf-8") as f:
        gradle = f.read()

    m = re.search(r"versionCode\s+(\d+)", gradle)
    if not m:
        print("没找到 versionCode")
        sys.exit(1)
    new_code = int(m.group(1)) + 1
    gradle = re.sub(r"versionCode\s+\d+", f"versionCode {new_code}", gradle)
    gradle = re.sub(r'versionName\s+"[^"]*"', f'versionName "{version}"', gradle)
    with open(GRADLE, "w", encoding="utf-8") as f:
        f.write(gradle)

    apk = f"xiaodou-v{version}.apk"
    with open(UPDATE, "w", encoding="utf-8") as f:
        json.dump({
            "versionCode": new_code,
            "versionName": version,
            "apk": apk,
            "changelog": (f"v{version}\n" + (note or "常规更新")),
        }, f, ensure_ascii=False, indent=2)

    with open(CHANGELOG, "r", encoding="utf-8") as f:
        old = f.read()
    with open(CHANGELOG, "w", encoding="utf-8") as f:
        f.write(old.replace("# 更新日志\n\n",
                            f"# 更新日志\n\n## v{version}\n\n- {note or '常规更新'}\n\n", 1))

    sh("./gradlew assembleRelease")

    src = os.path.join(ROOT, "app", "build", "outputs", "apk", "release", apk)
    if not os.path.exists(src):
        print(f"构建产物没找到: {src}")
        sys.exit(1)

    sh(f'git add -A && git commit -m "release: v{version}"')
    sh(f'git tag v{version}')
    print("\n下一步推上去（会触发 GitHub Actions 自动发版）：")
    sh("git push origin HEAD --tags", cwd=ROOT)


if __name__ == "__main__":
    main()
