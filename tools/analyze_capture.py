#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
分析从真机抓下来的 Steam 页面。

用法：
    python tools/analyze_capture.py <captures 目录或文件...>

回答三个问题：
1. 登录态有没有带上（页面里出现账号菜单 / "查看我的个人资料" 之类）；
2. 购买区到底有几个 section，分别是什么形态；
3. 「添加到库」这个按钮在不在、它的包号从哪儿能读出来
   （AddFreeLicense() / data-packageid / form input[subid]）。

只读文件，不联网，不改任何东西。
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")

PATTERNS = {
    "section_free": re.compile(r'id=["\']game_area_purchase_section_free_(\d+)["\']'),
    "section_add_to_cart": re.compile(r'id=["\']game_area_purchase_section_add_to_cart_(\d+)["\']'),
    "form_add_to_cart": re.compile(r'name=["\']add_to_cart_(\d+)["\']'),
    "input_subid": re.compile(r'name=["\']subid(?:\[\])?["\'][^>]*value=["\'](\d+)["\']'),
    "add_free_license": re.compile(r"AddFreeLicense\(\s*['\"]?(\d+)['\"]?"),
    "data_package": re.compile(r'data-(?:packageid|subid)=["\'](\d+)["\']'),
    "free_game_btn": re.compile(r'id=["\']freeGameBtn["\']'),
    "steam_run": re.compile(r"steam://run/(\d+)"),
    "add_to_library_text": re.compile(r"添加到库|添加至帐号|Add\s*to\s*(?:My\s*)?Library", re.IGNORECASE),
}

# 判断是否登录：这些串只会在已登录的商店页上出现
LOGGED_IN_MARKERS = [
    "查看我的个人资料",
    "个人资料",
    "account/licenses",
    "logout",
    "g_steamID",
    "steamLoginSecure",
]


def snippet(text: str, start: int, end: int, pad: int = 220) -> str:
    lo = max(0, start - pad)
    hi = min(len(text), end + pad)
    raw = re.sub(r"\s+", " ", text[lo:hi]).strip()
    return raw[:520]


def analyze(path: Path) -> None:
    text = path.read_text(encoding="utf-8", errors="replace")
    print(f"\n=== {path.name}  ({len(text)} bytes) ===")

    print("[登录态]")
    hits = [m for m in LOGGED_IN_MARKERS if m in text]
    print("  命中登录标记：" + (", ".join(hits) if hits else "无（很可能是未登录页面）"))

    print("[命中统计]")
    for name, pattern in PATTERNS.items():
        found = pattern.findall(text)
        if name in ("free_game_btn", "add_to_library_text"):
            count = len(found)
            shown = "存在" if count else "无"
        else:
            count = len(found)
            shown = ", ".join(dict.fromkeys(found)) if found else "无"
        print(f"  {name:<20} {count:>3}  {shown}")

    if "AddFreeLicense(" in text:
        print("\n[AddFreeLicense 上下文]")
        for match in PATTERNS["add_free_license"].finditer(text):
            print("  -> " + snippet(text, match.start(), match.end()))

    if "添加到库" in text or "添加至帐号" in text:
        print("\n[「添加到库」上下文]")
        for match in PATTERNS["add_to_library_text"].finditer(text):
            print("  -> " + snippet(text, match.start(), match.end()))

    sections = PATTERNS["section_free"].findall(text) + PATTERNS["section_add_to_cart"].findall(text)
    print("\n[购买区 section]")
    if sections:
        for value in dict.fromkeys(sections):
            kind = "free" if value in PATTERNS["section_free"].findall(text) else "add_to_cart"
            print(f"  {kind}: {value}")
    else:
        print("  无（说明 #game_area_purchase 里没有标准购买区，或抓的是整页但页面结构已变）")

    print("[结论提示]")
    has_form = bool(PATTERNS["form_add_to_cart"].findall(text))
    has_alf = bool(PATTERNS["add_free_license"].findall(text))
    has_pkg = bool(PATTERNS["data_package"].findall(text))
    if has_alf or has_pkg:
        print("  通道二可能有救：页面里存在 AddFreeLicense() 或 data-packageid")
    elif has_form:
        print("  只有加购表单：里面的 subid 是付费包的可能很大，必须靠 -100% 硬校验兜底")
    else:
        print("  没有任何包号来源：这条页面只能人工领取")


def main() -> int:
    args = sys.argv[1:]
    if not args:
        print(__doc__)
        return 1
    for arg in args:
        path = Path(arg)
        if path.is_dir():
            for file in sorted(path.glob("*.html")):
                analyze(file)
        elif path.is_file():
            analyze(path)
        else:
            print(f"跳过不存在的路径：{path}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
