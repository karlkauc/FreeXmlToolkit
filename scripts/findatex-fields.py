#!/usr/bin/env python3
"""Extracts the field definitions of the FinDatEx templates (EMT, EET, EPT, TPT) from their official
xlsx specifications (https://findatex.eu) into src/main/resources/plugins/findatex/templates.json,
which the FinDatEx plugin uses to check template files.

Usage: scripts/findatex-fields.py EMT=EMT.xlsx EET=EET.xlsx EPT=EPT.xlsx TPT7=TPT_V7.xlsx TPT8=TPT_V8.xlsx
       [EMT42=… EET112=… EPT20=…]
(needs openpyxl). Templates not named keep their entry of the current templates.json, so a single
template can be renewed when FinDatEx publishes a new version. Several versions of one template are all
kept; the plugin picks one by the version value of a file.

Besides the general M/O/C flag every field gets its flag per profile (the regulation or recipient a file is
made for: Solvency II, NW 675, SST, IORP for TPT; the SFDR / MiFID / IDD columns of EET; PRIIPs, UCITS, UK
for EPT), and in TPT the CIC categories and sub-categories it applies to.
"""
import json
import re
import sys

import openpyxl


def layout(template, name, definition, codification, flag, profiles, cic=None, num=0):
    """Columns (0-based) of a specification sheet; profiles = [(code, display, column or [columns])]."""
    return {"template": template, "name": name, "definition": definition, "codification": codification,
            "flag": flag, "profiles": profiles, "cic": cic, "num": num}


TPT_PROFILES = [("SOLVENCY_II", "Solvency II"), ("NW_675", "NW 675"), ("SST", "SST (FINMA)"),
                ("IORP_EIOPA_ECB", "IORP / EIOPA / ECB")]
EET_PROFILES = [("SFDR_PERIODIC", "SFDR Periodic"), ("SFDR_PRECONTRACT", "SFDR Pre-contract"),
                ("SFDR_ENTITY", "SFDR Entity"), ("MIFID_PRODUCTS", "MiFID Products"),
                ("IDD_PRODUCTS", "IDD Products"), ("MIFID_DISTRIBUTORS", "MiFID Distributors"),
                ("IDD_INSURERS", "IDD Insurers"), ("LOOK_THROUGH", "Look-through (FoF)")]


def columns(profiles, *cols):
    return [(code, display, col) for (code, display), col in zip(profiles, cols)]


# layout id -> the sheet's columns. An IORP column list (TPT V7) merges the IORP flag with the EIOPA / ECB
# reference columns: any entry there makes the field mandatory for that profile.
LAYOUT = {
    "EMT42": layout("EMT", 1, 3, 4, 6, [("EMT_BASE", "EMT (Mandatory)", 6)]),
    "EMT": layout("EMT", 1, 3, 4, 6, [("EMT_BASE", "EMT (Mandatory)", 6)]),
    "EET112": layout("EET", 1, 2, 3, 6, columns(EET_PROFILES, 8, 9, 10, 11, 12, 13, 14, 16)),
    "EET": layout("EET", 1, 2, 3, 6, columns(EET_PROFILES, 10, 11, 12, 13, 14, 15, 16, 18)),
    "EPT20": layout("EPT", 1, 2, 3, 6, [("PRIIPS_SYNC", "PRIIPs Sync", 5), ("PRIIPS_KID", "PRIIPs KID", 6),
                                        ("UCITS_KIID", "UCITS KIID", 7)]),
    "EPT": layout("EPT", 1, 2, 3, 6, [("PRIIPS_SYNC", "PRIIPs Sync", 5), ("PRIIPS_KID", "PRIIPs KID", 6),
                                      ("UK", "UK", 7)]),
    "TPT7": layout("TPT", 0, 2, 3, 10, columns(TPT_PROFILES, 10, 28, 29, [30, 31, 32, 33, 34]), cic=11),
    "TPT8": layout("TPT", 0, 2, 3, 5, columns(TPT_PROFILES, 5, 23, 24, 25), cic=6),
}
FLAG_RANK = {"M": 5, "C": 4, "O": 3, "I": 2, "N": 1, "": 0}
# EMT/EET/EPT codes are 00010_Name; TPT codes are 1_Name, 8b_Name, 125_Accrued_income_(Security Denominated Currency)
FIELD = re.compile(r"^(\d{5,6}_[\w -]+|\d{1,4}[a-z]?_[^\n]+)$")
CIC_CATEGORIES = "0123456789ABCDEF"
# TPT: identification codes and the field that says how they are coded; what type 1 means there
TPT_IDENTIFIERS = {
    "1_": ("2_", "isin"),
    "14_": ("15_", "isin"),
    "68_": ("69_", "isin"),
    "47_": ("48_", "lei"),
    "50_": ("51_", "lei"),
    "81_": ("82_", "lei"),
    "84_": ("85_", "lei"),
    "115_": ("116_", "lei"),
    "119_": ("120_", "lei"),
    "140_": ("141_", "lei"),
}
TPT_LABEL = "14_"


def clean(value, limit):
    text = re.sub(r"\s+", " ", str(value or "")).strip()
    return text if len(text) <= limit else text[: limit - 1] + "…"


# The specification's closed lists as the lines "1 - ISO 6166 for ISIN code", "3L - …", "A - …"
CLOSED_LIST_LINE = re.compile(r"^\s*(?:(\d+[a-zA-Z]?)\s*[-–.]|([A-Za-z])\s*[-–])\s+(.+)$", re.M)


def closed_list(raw):
    """The codes of a closed list written as one line per code, or [] (a single long line is prose)."""
    entries = [(m.group(1) or m.group(2), m.group(3).strip()) for m in CLOSED_LIST_LINE.finditer(raw)]
    if len(entries) == 1 and len(entries[0][1]) > 200:
        return []
    return list(dict.fromkeys(code for code, _ in entries))


def field_type(code, codification, raw):
    c = codification
    lower = c.lower()
    if re.search(r"yyyy-mm-dd\s*[;/]\s*yyyy-mm-dd", lower):
        return {"type": "dateList"}
    if "hh:mm:ss" in c:
        return {"type": "datetime"}
    if re.fullmatch(r"YYYY-MM-DD\s+ISO 8601", c):
        return {"type": "date"}
    quoted = [q for q in dict.fromkeys(t.strip() for t in re.findall(r'"([A-Za-z0-9 _-]{1,40})"', raw))
              if q and q.upper() != "YYYY-MM-DD"]
    if "yyyy-mm-dd" in lower and len(quoted) >= 2:
        return {"type": "date", "values": quoted}  # '"1"= annual / … / YYYY-MM-DD = fixed date'
    if lower.startswith("use the following priority"):
        return {"type": "identifier"}
    if lower.startswith("one of the options in the following closed list"):
        values = closed_list(raw)
        return {"type": "identifierType", "values": values} if values else {"type": "identifierType"}
    if lower.startswith("cic code") or ("_CIC_" in code and re.fullmatch(r"alphanumeric\s*\(4\)", lower)):
        return {"type": "cic"}
    if re.search(r"iso 3166-1 alpha.2", lower):
        return {"type": "country"}
    if "iso 4217" in lower:
        return {"type": "currency"}
    if "iso 17442" in lower or code.endswith("_LEI"):
        return {"type": "lei"}
    if "nace" in lower:
        return {"type": "nace"}
    m = re.fullmatch(r"(?:number\s*\[\s*(\d+)\s*-\s*(\d+)\s*\]|(\d+)\s*[-–]\s*(\d+)(?: or Empty)?|(\d+) to (\d+))", c, re.I)
    if m:
        lo, hi = [g for g in m.groups() if g is not None]
        return {"type": "integer", "min": int(lo), "max": int(hi)}
    if lower == "integer":
        return {"type": "integer"}
    listed = closed_list(raw)
    if len(listed) >= 2:
        return {"type": "enum", "values": listed}
    if lower.startswith("floating decimal") or lower.startswith("number with decimal") \
            or lower.startswith("number of units") or lower.startswith("number with floating decimal"):
        # "floating decimal or V or S or M or L or H": a number or one of the letters
        letters = list(dict.fromkeys(re.findall(r"\b[oO][rR]\s+([A-Z])(?![a-zA-Z])", c)))
        return {"type": "number", "values": letters} if letters else {"type": "number"}
    m = re.fullmatch(r"(?:alphanum\s*\(\s*max\s*(\d+)\s*\)|string\s*\[\s*(\d+)\s*\]|alpha\s*\(\s*max\s*(\d+)\s*\))", c, re.I)
    if m:
        return {"type": "text", "max": int(next(g for g in m.groups() if g))}
    # Closed lists of quoted values: 'Alpha (1) ("Y" = yes "N"= no)', '"Fixed" or "Floating"',
    # 'Frequency ("0" = other than / "1" = annual / …)', '"Bullet", "Sinkable", empty if non applicable'
    if len(quoted) >= 2 and "e.g." not in lower and "example" not in lower:
        return {"type": "enum", "values": quoted}
    # TPT closed integer lists: "Integer return corresponding to the following closed list: 0 = non-listed 1 = EEA"
    if lower.startswith("integer return corresponding to the following closed list"):
        values = re.findall(r"(?:^|\s)(\d{1,2})\s*=", c)
        if len(values) >= 2:
            return {"type": "enum", "values": list(dict.fromkeys(values))}
    # Closed lists of short codes: "Y / N", "Y / N / Neutral", "R / P / B / N", "1 or 2", "S or SF or U"
    if ";" not in c:
        parts = [p.strip() for p in re.split(r"\s*/\s*|\s+or\s+", c) if p.strip()]
        if 2 <= len(parts) <= 12 and all(re.fullmatch(r"[A-Za-z0-9]{1,8}", p) for p in parts):
            return {"type": "enum", "values": parts}
    m = re.search(r"alphanum(?:eric)?\s*\(?\s*(?:max\s*)?(\d+)\s*\)?", c, re.I) or re.search(r"alpha\s*\(?\s*(\d+)\s*\)?", c, re.I)
    if m:
        return {"type": "text", "max": int(m.group(1))}
    return {"type": "text"}


def flag_of(row, col):
    """A cell of a Mandatory/Conditional/Optional column as M, C, O, I, N (not applicable) or ""."""
    text = str(row[col] or "").strip().upper() if len(row) > col else ""
    return "N" if text in ("N/A", "NA") else text if text in ("M", "C", "O", "I") else ""


def profile_flag(row, col):
    if isinstance(col, int):
        return flag_of(row, col)
    # the IORP flag, then reference columns where any entry means the field is needed
    flags = [flag_of(row, col[0])] + ["M" if len(row) > c and str(row[c] or "").strip() else "" for c in col[1:]]
    return max(flags, key=FLAG_RANK.get)


def sub_categories(text, category):
    """TPT: the CIC sub-categories a cell like 'x for convertible bonds "22" or "29"' / 'x for D4, D5' names."""
    subs = [t[1] for t in re.findall(r'"\s*([0-9A-Fa-f][0-9A-Za-z])\s*"', text) if t[0].upper() == category]
    m = re.search(r"\bfor\b", text, re.I)
    if m:
        subs += [t[1] for t in re.split(r"[^0-9A-Za-z]+", text[m.end():]) if len(t) == 2 and t[0].upper() == category]
    return "".join(dict.fromkeys(c.upper() for c in subs))


def extract(layout_id, path):
    lay = LAYOUT[layout_id]
    template, name_col, def_col, cod_col, flag_col, cic_col = (lay["template"], lay["name"], lay["definition"],
                                                               lay["codification"], lay["flag"], lay["cic"])
    wb = openpyxl.load_workbook(path, read_only=True, data_only=True)
    sheet = next(s for s in wb.sheetnames if s.startswith(template))
    fields, sections = [], 0
    version = None
    for row in wb[sheet].iter_rows(values_only=True):
        if not row:
            continue
        name = row[name_col] if len(row) > name_col else None
        if isinstance(name, str) and FIELD.match(name.strip()):
            code = re.sub(r"\s+", "" if template != "TPT" else " ", name.strip())
            raw = str(row[cod_col] or "")
            codification = clean(raw, 300)
            info = {"code": code,
                    "num": code.split("_", 1)[0] if template == "TPT" else str(row[lay["num"]]).strip(),
                    "definition": clean(row[def_col], 200), "codification": codification,
                    "flag": flag_of(row, flag_col), "section": sections}
            flags = {p: f for p, _, col in lay["profiles"] if (f := profile_flag(row, col))}
            if flags:
                info["flags"] = flags
            if template == "TPT":
                info["path"] = clean(row[1], 200)
            if cic_col is not None:
                cells = [str(row[cic_col + i] or "").strip() if len(row) > cic_col + i else ""
                         for i in range(len(CIC_CATEGORIES))]
                info["cic"] = "".join(cat for cat, cell in zip(CIC_CATEGORIES, cells) if cell)
                subs = {cat: s for cat, cell in zip(CIC_CATEGORIES, cells) if (s := sub_categories(cell, cat))}
                if subs:
                    info["cicSub"] = subs
            info.update(field_type(code, codification, raw))
            if code.endswith("_Version"):
                listed = re.findall(r"V\d+(?:\.\d+)*(?:UK)?", codification)
                if template == "TPT":
                    version = listed[-1]  # the list gives the history; the newest is this sheet's
                    info["values"] = [version]
                else:
                    version = version or codification.split(" or ")[0].strip()
                    info["values"] = [v.strip() for v in codification.split(" or ")]
                info["type"] = "version"
            fields.append(info)
        elif template == "TPT":
            first = row[0] if row else None
            if isinstance(first, str) and first.strip() and first.strip() != "NUM_DATA" and fields:
                sections += 1  # a section heading after the first fields
        elif isinstance(row[0], str) and row[0].strip() and row[0].strip() != "NUM" and not name and fields:
            sections += 1  # a section heading after the first fields
    # a profile without a column of its own in this version (EPT: PRIIPs Sync, UK) has nothing to check
    flagged = {code for f in fields for code in f.get("flags", {})}
    result = {"template": template, "version": version, "sheet": sheet,
              "profiles": [{"code": code, "display": display} for code, display, _ in lay["profiles"] if code in flagged],
              "fields": fields}
    link_identifiers(fields)
    if template == "TPT":
        result["label"] = next(f["code"] for f in fields if f["code"].startswith(TPT_LABEL))
    return result


def link_identifiers(fields):
    """Identification codes name their type field and what type 1 is. TPT: by field number; where the type
    field is no longer maintained (V8: 116, 120, 141) the code is an LEI outright."""
    by_prefix = {f["code"].split("_", 1)[0] + "_": f for f in fields}
    for prefix, (type_prefix, kind) in TPT_IDENTIFIERS.items():
        field, type_field = by_prefix.get(prefix), by_prefix.get(type_prefix)
        if not field or not type_field:
            continue
        if type_field["flag"] == "N":
            field["type"] = kind
            continue
        field["type"] = "identifier"
        field["typeField"] = type_field["code"]
        field["type1"] = kind
        values = type_field.get("values")
        type_field["type"] = "identifierType"
        if values:
            type_field["values"] = values
    # EMT, EET, EPT: the instrument's identification code is followed by its type field; type 1 is an ISIN
    for field, type_field in zip(fields, fields[1:]):
        if field["type"] == "identifier" and "typeField" not in field and type_field["type"] == "identifierType":
            field["typeField"] = type_field["code"]
            field["type1"] = "isin"


def main():
    args = [a.split("=", 1) for a in sys.argv[1:]]
    if not args or any(len(a) != 2 or a[0] not in LAYOUT for a in args):
        sys.exit(__doc__)
    target = "src/main/resources/plugins/findatex/templates.json"
    try:
        with open(target, encoding="utf-8") as f:
            current = json.load(f)["templates"]
    except FileNotFoundError:
        current = []
    fresh = {layout_id: extract(layout_id, path) for layout_id, path in args}
    renewed = {(t["template"], t["version"]) for t in fresh.values()}
    out = [t for t in current if (t["template"], t["version"]) not in renewed]
    out += fresh.values()
    order = {"EMT": 0, "EET": 1, "EPT": 2, "TPT": 3}
    out.sort(key=lambda t: (order.get(t["template"], 9), [int(n) for n in re.findall(r"\d+", t["version"] or "0")]))
    with open(target, "w", encoding="utf-8") as f:
        json.dump({"source": "FinDatEx template specifications, https://findatex.eu", "templates": out}, f,
                  ensure_ascii=False, indent=1)
    for t in out:
        print(t["template"], t["version"], len(t["fields"]), "fields")


if __name__ == "__main__":
    main()
