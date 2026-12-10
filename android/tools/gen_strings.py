#!/usr/bin/env python3
"""Writes android/app/src/main/res/values{,-de}/strings.xml from the web client's words.

The keys are the entries of StringKey and PluralKey in
android/screens/src/main/kotlin/org/smokedetector/screens/Text.kt (one entry per line:
`Name("res_name", "web.key" or null, Arg.Text, ...)`). The words of a key with a web key are taken from
web/src/i18n/en.ts and de.ts, so the clients say the same; the words of a key without one come from
native-strings.json next to this script. Placeholders become Android's (`{{x}}` -> `%1$s` or `%1$d`, as the
entry declares), `_one`/`_other` keys become <plurals>. `app_name` (web `app.name`) and the keys of
native-strings.json are always written.

Run from anywhere:  python3 -I android/tools/gen_strings.py
ScreensStringsTest (in :screens) checks the result against the web files.
"""
import json
import pathlib
import re
import sys
from xml.sax.saxutils import escape

ROOT = pathlib.Path(__file__).resolve().parents[2]
KEYS = ROOT / "android/screens/src/main/kotlin/org/smokedetector/screens/Text.kt"
WEB = ROOT / "web/src/i18n"
NATIVE = pathlib.Path(__file__).resolve().parent / "native-strings.json"
RES = ROOT / "android/app/src/main/res"

ENTRY = re.compile(r'^\s*\w+\("(\w+)",\s*(null|"[\w.]+")((?:,\s*Arg\.\w+)*)\),?\s*$')


def read_entries():
    """(enum name, res name, web key or None, [arg kinds]) of StringKey and PluralKey."""
    entries = {"StringKey": [], "PluralKey": []}
    current = None
    for line in KEYS.read_text(encoding="utf-8").splitlines():
        start = re.match(r"public enum class (StringKey|PluralKey)\b", line)
        if start:
            current = start.group(1)
            continue
        if current and line.startswith("}"):
            current = None
            continue
        if current:
            match = ENTRY.match(line)
            if match:
                web = None if match.group(2) == "null" else match.group(2).strip('"')
                args = re.findall(r"Arg\.(\w+)", match.group(3))
                entries[current].append((match.group(1), web, args))
    return entries


def parse_ts(path):
    """The texts of the object literal `export const xx... = { ... }` as {"a.b.c": "text"}."""
    source = path.read_text(encoding="utf-8")
    at = source.index("= {", source.index("export const")) + 2
    texts = {}

    def skip(i):
        while i < len(source):
            if source[i].isspace():
                i += 1
            elif source.startswith("//", i):
                i = source.index("\n", i)
            elif source.startswith("/*", i):
                i = source.index("*/", i) + 2
            else:
                break
        return i

    def string(i):
        quote = source[i]
        i += 1
        out = []
        while source[i] != quote:
            if source[i] == "\\":
                i += 1
                out.append({"n": "\n", "t": "\t"}.get(source[i], source[i]))
            else:
                out.append(source[i])
            i += 1
        return "".join(out), i + 1

    def obj(i, prefix):
        assert source[i] == "{", (path, i)
        i += 1
        while True:
            i = skip(i)
            if source[i] == "}":
                return i + 1
            if source[i] in "'\"":
                key, i = string(i)
            else:
                key = re.match(r"[A-Za-z_$][\w$]*", source[i:]).group(0)
                i += len(key)
            i = skip(i)
            assert source[i] == ":", (path, i)
            i = skip(i + 1)
            if source[i] == "{":
                i = obj(i, prefix + key + ".")
            else:
                texts[prefix + key], i = string(i)
            i = skip(i)
            if source[i] == ",":
                i += 1

    obj(at, "")
    return texts


def android_text(text, args):
    """Web words to the text of an Android resource (escaped for aapt and for XML)."""
    names = []

    def placeholder(match):
        name = match.group(1).split(",")[0].strip()
        if name not in names:
            names.append(name)
        index = names.index(name)
        kind = args[index] if index < len(args) else "Text"
        return "%{}${}".format(index + 1, "d" if kind == "Number" else "s")

    if args:
        text = text.replace("%", "%%")
    # slice 3: a bare `%` (the web's "40 % less"). With arguments it was escaped as `%%` just above: the UI formats the
    # text, which makes it `%` again. Without arguments it is refused, because the UI shows such a text as it is (no
    # formatting turns `%%` back into `%`) and aapt would take a lone `%` for a broken placeholder: a key whose words
    # have a `%` must declare its arguments, or get words of its own. test_gen_strings.py checks both.
    elif "%" in text:
        raise SystemExit(f"A % in a text without arguments; give the key its arguments or other words: {text}")
    text = re.sub(r"\{\{([^}]+)\}\}", placeholder, text)
    if len(names) != len(args):
        raise SystemExit(f"Placeholders {names} do not match the declared {args}: {text}")
    text = text.replace("\\", "\\\\").replace("'", "\\'").replace('"', '\\"').replace("\n", "\\n")
    if text[:1] in "@?":
        text = "\\" + text
    return escape(text)


def main():
    entries = read_entries()
    native = {k: v for k, v in json.loads(NATIVE.read_text(encoding="utf-8")).items() if not k.startswith("_")}
    for language, folder in (("en", "values"), ("de", "values-de")):
        web = parse_ts(WEB / f"{language}.ts")
        lines = [
            '<?xml version="1.0" encoding="utf-8"?>',
            "<!-- Generated by android/tools/gen_strings.py from web/src/i18n/" + language + ".ts and",
            "     android/tools/native-strings.json. Do not edit: change the web words or the JSON, and run the script. -->",
            "<resources>",
            f'    <string name="app_name">{android_text(web["app.name"], [])}</string>',
        ]
        for name, words in native.items():
            if not any(res == name for res, _, _ in entries["StringKey"]):
                lines.append(f'    <string name="{name}">{android_text(words[language], [])}</string>')
        for res, key, args in entries["StringKey"]:
            words = web[key] if key else native[res][language]
            lines.append(f'    <string name="{res}">{android_text(words, args)}</string>')
        for res, key, args in entries["PluralKey"]:
            lines.append(f'    <plurals name="{res}">')
            for quantity in ("one", "other"):
                lines.append(f'        <item quantity="{quantity}">{android_text(web[f"{key}_{quantity}"], args)}</item>')
            lines.append("    </plurals>")
        lines.append("</resources>")
        target = RES / folder / "strings.xml"
        target.write_text("\n".join(lines) + "\n", encoding="utf-8")
        print(f"{target.relative_to(ROOT)}: {len(entries['StringKey'])} strings, {len(entries['PluralKey'])} plurals")


if __name__ == "__main__":
    sys.exit(main())
