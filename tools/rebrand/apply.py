#!/usr/bin/env python3
"""apply.py <core folder>: puts Kanaluma's name and logo into a copy of OwnTV_Core before it is built.

This app is a modified version of OwnTV and must not be mistaken for it. The texts about OwnTV's own shared
servers and its translation project keep the name: those are still OwnTV's.
"""
import re
import shutil
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
NAME = "Kanaluma"
STILL_OWNTV = re.compile(r'name="(?:settings_metadata_|settings_open_subtitles_|settings_language_help_translate|settings_language_contribution)')

core_res = Path(sys.argv[1]) / "core/src/main/res"
theirs = {p.relative_to(core_res) for p in core_res.rglob("*") if p.is_file() and p.name.startswith("owntv_")}
ours = {p.relative_to(HERE / "res") for p in (HERE / "res").rglob("*") if p.is_file()}
# The adaptive icons only point at the drawings; anything else left over would still be OwnTV's logo.
left = sorted(str(p) for p in theirs - ours if "anydpi" not in str(p))
if left:
    sys.exit("No Kanaluma drawing for: " + ", ".join(left))
shutil.copytree(HERE / "res", core_res, dirs_exist_ok=True)

changed = 0
element = re.compile(r"<(string|plurals|string-array)\b[^>]*>.*?</\1>", re.S)
for file in sorted(core_res.glob("values*/*.xml")):
    text = file.read_text(encoding="utf-8")
    new = element.sub(lambda m: m.group(0) if STILL_OWNTV.search(m.group(0)) else re.sub(r"(?<![/\w])OwnTV", NAME, m.group(0)), text)
    if new != text:
        file.write_text(new, encoding="utf-8")
        changed += 1
if changed < 20:
    sys.exit(f"Only {changed} text files had the name; core's texts have moved.")
print(f"Renamed {changed} text files and {len(ours)} drawings.")
