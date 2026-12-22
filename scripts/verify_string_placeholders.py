#!/usr/bin/env python3
"""Validate Android string resource XML and printf placeholder parity across locales.

Checks every values-<locale>/strings.xml against values/strings.xml in each module
(app, wear) so community translations (e.g. from Weblate PRs) cannot ship broken XML
or mismatched format specifiers (%1$s, %2$d, etc.) that crash String.format() at runtime.
"""
from __future__ import annotations

import argparse
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

# Matches Android/Java printf format specifiers, ignoring escaped '%%'
PLACEHOLDER_RE = re.compile(
    r"%(?:(?P<pos>\d+)\$)?(?P<flags>[-#+ 0,(]*)(?P<width>\d+)?(?:\.(?P<prec>\d+))?(?P<conv>[bBhHsScCdoxXeEfgGaAtT])"
)


def extract_placeholders(text: str) -> list[tuple[str, str]]:
    """Return canonical list of (positional_or_index, conversion_char) placeholders."""
    # Remove escaped literal percents before scanning
    cleaned = text.replace("%%", "")
    result: list[tuple[str, str]] = []
    implicit_idx = 0
    for match in PLACEHOLDER_RE.finditer(cleaned):
        pos = match.group("pos")
        if pos is None:
            implicit_idx += 1
            pos = str(implicit_idx)
        conv = match.group("conv").lower()
        result.append((pos, conv))
    return sorted(result)


def element_text(elem: ET.Element) -> str:
    return "".join(elem.itertext())


def parse_strings(path: Path) -> tuple[dict[str, str], dict[str, dict[str, str]]]:
    tree = ET.parse(path)
    root = tree.getroot()
    strings: dict[str, str] = {}
    plurals: dict[str, dict[str, str]] = {}
    for child in root:
        name = child.attrib.get("name")
        if not name:
            continue
        if child.tag == "string":
            if child.attrib.get("formatted", "true").lower() == "false":
                continue
            strings[name] = element_text(child)
        elif child.tag == "plurals":
            items: dict[str, str] = {}
            for item in child:
                if item.tag == "item" and "quantity" in item.attrib:
                    items[item.attrib["quantity"]] = element_text(item)
            plurals[name] = items
    return strings, plurals


def check_module(res_dir: Path) -> list[str]:
    errors: list[str] = []
    base_file = res_dir / "values" / "strings.xml"
    if not base_file.exists():
        return errors
    try:
        base_strings, base_plurals = parse_strings(base_file)
    except ET.ParseError as exc:
        return [f"{base_file}: XML parse error: {exc}"]

    for locale_dir in sorted(res_dir.glob("values-*")):
        locale_file = locale_dir / "strings.xml"
        if not locale_file.exists():
            continue
        try:
            loc_strings, loc_plurals = parse_strings(locale_file)
        except ET.ParseError as exc:
            errors.append(f"{locale_file}: XML parse error: {exc}")
            continue

        for name, text in loc_strings.items():
            if name not in base_strings:
                continue
            expected = extract_placeholders(base_strings[name])
            actual = extract_placeholders(text)
            if expected != actual:
                errors.append(
                    f"{locale_file}: <string name=\"{name}\"> placeholder mismatch: "
                    f"expected {expected}, got {actual}"
                )

        for name, items in loc_plurals.items():
            if name not in base_plurals:
                continue
            base_items = base_plurals[name]
            ref_text = base_items.get("other") or next(iter(base_items.values()), "")
            expected = extract_placeholders(ref_text)
            for qty, text in items.items():
                actual = extract_placeholders(text)
                if expected and actual != expected:
                    # Allow singular 'one' omitting numeric count only if base 'one' also does
                    if qty in base_items and extract_placeholders(base_items[qty]) == actual:
                        continue
                    errors.append(
                        f"{locale_file}: <plurals name=\"{name}\">[{qty}] placeholder mismatch: "
                        f"expected {expected}, got {actual}"
                    )

    return errors


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--root",
        type=Path,
        default=Path(__file__).resolve().parent.parent,
        help="Repository root directory",
    )
    args = parser.parse_args(argv)
    all_errors: list[str] = []
    for module in ("app", "wear"):
        res_dir = args.root / module / "src" / "main" / "res"
        if res_dir.is_dir():
            all_errors.extend(check_module(res_dir))
    if all_errors:
        for err in all_errors:
            print(f"ERROR: {err}", file=sys.stderr)
        return 1
    print("String XML and placeholder parity OK across all locales.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
