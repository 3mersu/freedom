#!/usr/bin/env python3
"""Rebuilds the lists of names in src/main/assets. Run it now and then: new makers appear every week.

The source is Wireshark (GPL-2.0-or-later), which compiles them from the public IEEE registries (MAC
prefixes) and from the Bluetooth SIG assigned numbers (company ids and UUIDs).
"""
import collections
import pathlib
import re
import urllib.request

WIRESHARK = "https://gitlab.com/wireshark/wireshark/-/raw/master/epan/"
ASSETS = pathlib.Path(__file__).parent / "src/main/assets"


def table(source, name):
    """The rows of one C array, as (id bytes or number, last string)."""
    body = re.search(name + r"\[\]\s*=\s*\{(.*?)\n\};", source, re.S).group(1)
    for line in body.splitlines():
        row = re.match(r'\s*\{\s*(\{[^}]*\}|0x[0-9A-Fa-f]+)\s*,\s*(.*?)\s*\},?\s*$', line)
        if row:
            text = re.findall(r'"((?:[^"\\]|\\.)*)"', row.group(2))
            if text:
                yield row.group(1), re.sub(r"\\(.)", r"\1", text[-1]).strip()


def write(name, lines):
    ASSETS.mkdir(parents=True, exist_ok=True)
    (ASSETS / name).write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(name, len(lines))


def fetch(path):
    return urllib.request.urlopen(WIRESHARK + path).read().decode("utf-8")


# One line per maker, "name<TAB>prefix prefix …": each prefix has 6, 7 or 9 hex digits.
manuf = fetch("manuf-data.c")
makers = collections.defaultdict(list)
for digits, array in ((6, "global_manuf_oui24_table"), (7, "global_manuf_oui28_table"), (9, "global_manuf_oui36_table")):
    for key, name in table(manuf, array):
        prefix = "".join(re.findall(r"0x([0-9A-Fa-f]{2})", key)).upper()[:digits]
        makers[name].append(prefix)
write("makers.txt", [f"{name}\t{' '.join(sorted(makers[name]))}" for name in sorted(makers)])

data = fetch("dissectors/data-bluetooth.c")
for file, array in (("uuids.txt", "bluetooth_uuid_vals"), ("companies.txt", "bluetooth_company_id_vals")):
    names = {int(key, 16): name for key, name in table(data, array)}
    write(file, [f"{key:04X}\t{names[key]}" for key in sorted(names)])
