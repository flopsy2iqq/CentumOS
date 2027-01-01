"""Writes the English and the Russian texts of an app from one table, and checks them against the code.

Usage: python strings.py <module> [table], with the table in <module>/strings.tsv: name, English, Russian. A name that
starts with "*" is a plural, and its forms are separated by "|": one|other in English, one|few|many|other in Russian.
"""
import glob, re, sys

def esc(text):
    return text.replace("&", "&amp;").replace("<", "&lt;").replace("'", "\\'").replace('"', '\\"')

module, table = (sys.argv[1:] + ["strings"])[:2]
rows = [line.rstrip("\n").split("\t") for line in open(f"{module}/{table}.tsv", encoding="utf-8") if line.strip() and not line.startswith("#")]
out = {"values": [], "values-ru": []}
for row in rows:
    assert len(row) == 3, row
    name, english, russian = row
    for folder, text, forms in (("values", english, ["one", "other"]), ("values-ru", russian, ["one", "few", "many", "other"])):
        if name.startswith("*"):
            parts = text.split("|")
            assert len(parts) == len(forms), row
            items = "".join(f'\n        <item quantity="{form}">{esc(part)}</item>' for form, part in zip(forms, parts))
            out[folder].append(f'    <plurals name="{name[1:]}">{items}\n    </plurals>')
        elif english == russian:
            if folder == "values":
                out[folder].append(f'    <string name="{name}" translatable="false">{esc(text)}</string>')
        else:
            out[folder].append(f'    <string name="{name}">{esc(text)}</string>')
for folder, lines in out.items():
    with open(f"{module}/src/main/res/{folder}/{table}.xml", "w", encoding="utf-8", newline="\n") as file:
        file.write('<?xml version="1.0" encoding="utf-8"?>\n<resources>\n' + "\n".join(lines) + "\n</resources>\n")
code = "".join(open(f, encoding="utf-8").read() for f in glob.glob(f"{module}/src/main/**/*.kt", recursive=True))
code += "".join(open(f, encoding="utf-8").read() for f in glob.glob(f"{module}/src/main/**/*.xml", recursive=True) if "values" not in f)
used = set(re.findall(r"(?<!android\.)R\.(?:string|plurals)\.(\w+)", code)) | set(re.findall(r"@string/(\w+)", code))
known = {row[0].lstrip("*") for row in rows}
others = "".join(open(f, encoding="utf-8").read() for f in glob.glob(f"{module}/src/main/res/values/*.xml") if not f.endswith(f"{table}.xml"))
others = set(re.findall(r'name="(\w+)"', others))
assert not known & others, known & others
print(module, "missing", sorted(used - known - others), "unused", sorted(known - used))
