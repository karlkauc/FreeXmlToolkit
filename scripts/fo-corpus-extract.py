#!/usr/bin/env python3
"""Extracts the XSL-FO documents of Apache FOP's layout-engine test cases into a test corpus.

Every FOP test case (``fop/test/layoutengine/standard-testcases/*.xml``) wraps a complete
``<fo:root>`` in ``<testcase><fo>…</fo><checks>…</checks></testcase>``. The checks test FOP's
layout and are left out; the FO documents are what FreeXmlToolkit's own render path is tested
with (``FoConformanceCorpusTest``). ``<variables>`` (``##name`` placeholders) are substituted.

The FO text is cut out verbatim (no XML re-serialisation), so prefixes, whitespace and
comments stay exactly as FOP's tests have them. Each output file is ``<case>.fo`` in the
output folder; the images the selected cases reference are copied to
``<out>/../resources/images`` so the cases' ``../resources/images/…`` references resolve
relative to the FO file, as in FOP's own tree.

Usage:
    python3 -I scripts/fo-corpus-extract.py <fop-src>/fop/test <out-cases-dir> [--list names.txt]

``--list`` restricts the extraction to the case names (without .xml) in the file, one per line.
"""
import argparse
import pathlib
import re
import shutil
import sys
import xml.etree.ElementTree as ET

LICENSE_HEADER = """<!--
  From Apache FOP 2.12, fop/test/layoutengine/standard-testcases/{name}.xml
  (only the <fo> part; the layout checks are left out).
  Licensed to the Apache Software Foundation (ASF) under the Apache License, Version 2.0:
  http://www.apache.org/licenses/LICENSE-2.0
-->
"""

IMAGE_REF = re.compile(r"\.\./resources/images/([^\"')\s]+)")


def extract(case: pathlib.Path) -> str | None:
    text = case.read_text(encoding="utf-8")
    start = text.find("<fo>")
    end = text.rfind("</fo>")
    if start < 0 or end < 0:
        return None
    fo = text[start + len("<fo>"):end].strip()
    root = ET.fromstring(text.encode("utf-8"))
    variables = root.find("variables")
    if variables is not None:
        for var in variables:
            fo = fo.replace("##" + var.tag, (var.text or "").strip())
    return fo


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("fop_test", type=pathlib.Path, help="<fop-src>/fop/test")
    parser.add_argument("out", type=pathlib.Path, help="folder for the .fo files")
    parser.add_argument("--list", type=pathlib.Path, help="case names to extract, one per line")
    args = parser.parse_args()

    cases_dir = args.fop_test / "layoutengine" / "standard-testcases"
    wanted = None
    if args.list:
        wanted = {line.strip() for line in args.list.read_text().splitlines()
                  if line.strip() and not line.startswith("#")}

    args.out.mkdir(parents=True, exist_ok=True)
    images = set()
    written = 0
    for case in sorted(cases_dir.glob("*.xml")):
        name = case.stem
        if wanted is not None and name not in wanted:
            continue
        fo = extract(case)
        if fo is None:
            print(f"skip (no <fo>): {name}", file=sys.stderr)
            continue
        images.update(IMAGE_REF.findall(fo))
        content = '<?xml version="1.0" encoding="UTF-8"?>\n' + LICENSE_HEADER.format(name=name) + fo + "\n"
        (args.out / f"{name}.fo").write_text(content, encoding="utf-8")
        written += 1

    image_out = args.out.parent / "resources" / "images"
    copied = 0
    for image in sorted(images):
        source = args.fop_test / "resources" / "images" / image
        if source.is_file():
            target = image_out / image
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(source, target)
            copied += 1
        else:
            print(f"missing image (case expects it missing?): {image}", file=sys.stderr)
    if wanted is not None:
        missing = wanted - {p.stem for p in args.out.glob("*.fo")}
        for name in sorted(missing):
            print(f"not found: {name}", file=sys.stderr)
    print(f"{written} cases, {copied} images")
    return 0


if __name__ == "__main__":
    sys.exit(main())
