# -*- coding: utf-8 -*-
"""Build shared/catalog/catalog.json for EasyCase (易病历) and copy it into both clients.

Usage: python tools/build_catalog.py
"""
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(Path(__file__).resolve().parent))

from catalog_common import (  # noqa: E402
    SCHEMA_VERSION, UPDATED_AT, PATIENT_FIELDS, HPI_GUIDE, AI_PRESETS,
)
import catalog_templates_a  # noqa: E402
import catalog_templates_b  # noqa: E402

ALLOWED_TYPES = {"text", "textarea", "select", "multi", "number", "date", "computed"}
ALLOWED_APPLIES = {None, "female"}
ALLOWED_PRIORITIES = {"high", "normal"}


def validate(catalog):
    errors = []
    tids = set()
    for t in catalog["templates"]:
        tid = t["id"]
        if tid in tids:
            errors.append(f"duplicate template id: {tid}")
        tids.add(tid)
        for key in ("name", "shortName", "department", "accent", "icon", "description",
                    "suitableFor", "aiFocus"):
            if not str(t.get(key, "")).strip():
                errors.append(f"{tid}: missing {key}")
        if t.get("defaultGender") not in (None, "female", "male"):
            errors.append(f"{tid}: bad defaultGender")
        sec_ids, field_ids, cl_ids, rf_ids = set(), set(), set(), set()
        req_count = 0
        for sec in t["sections"]:
            sid = sec["id"]
            if sid in sec_ids:
                errors.append(f"{tid}: duplicate section id {sid}")
            sec_ids.add(sid)
            if not sec["fields"]:
                errors.append(f"{tid}/{sid}: no fields")
            for f in sec["fields"]:
                fid = f["id"]
                if fid in field_ids:
                    errors.append(f"{tid}: duplicate field id {fid}")
                field_ids.add(fid)
                if f["type"] not in ALLOWED_TYPES:
                    errors.append(f"{tid}/{fid}: bad type {f['type']}")
                if f.get("appliesTo") not in ALLOWED_APPLIES:
                    errors.append(f"{tid}/{fid}: bad appliesTo {f.get('appliesTo')}")
                if f["type"] in ("select", "multi") and len(f.get("options", [])) < 2:
                    errors.append(f"{tid}/{fid}: {f['type']} needs >=2 options")
                if f["type"] == "computed" and not f.get("formula"):
                    errors.append(f"{tid}/{fid}: computed needs formula")
                if f["required"] and f["type"] == "computed":
                    errors.append(f"{tid}/{fid}: computed field cannot be required")
                if f["required"]:
                    req_count += 1
            if sec.get("normalPreset") and not any(f.get("normal") for f in sec["fields"]):
                errors.append(f"{tid}/{sid}: normalPreset section has no normal findings to apply")
        for item in t["checklist"]:
            cid = item["id"]
            if cid in cl_ids:
                errors.append(f"{tid}: duplicate checklist id {cid}")
            cl_ids.add(cid)
            if item["priority"] not in ALLOWED_PRIORITIES:
                errors.append(f"{tid}/{cid}: bad priority")
            if item.get("group", "").strip() == "":
                errors.append(f"{tid}/{cid}: empty group")
        for rf in t["redFlags"]:
            if rf["id"] in rf_ids:
                errors.append(f"{tid}: duplicate red flag id {rf['id']}")
            rf_ids.add(rf["id"])
            if not rf.get("keywords") or not rf.get("message"):
                errors.append(f"{tid}/{rf['id']}: red flag needs keywords and message")
            for kw in rf["keywords"] + rf.get("requires", []):
                if not kw.strip():
                    errors.append(f"{tid}/{rf['id']}: empty keyword")
        if not t["differentials"]:
            errors.append(f"{tid}: no differentials")
        if req_count < 10:
            errors.append(f"{tid}: suspiciously few required fields ({req_count})")
        # patch ids must be resolvable -> field ids are the contract
        if "hpi.story" not in field_ids:
            errors.append(f"{tid}: missing hpi.story")
        if "chief.complaint" not in field_ids:
            errors.append(f"{tid}: missing chief.complaint")
    if len(catalog["templates"]) < 12:
        errors.append("expected at least 12 templates")
    return errors


def build_catalog():
    templates = catalog_templates_a.build() + catalog_templates_b.build()
    catalog = {
        "schemaVersion": SCHEMA_VERSION,
        "app": "易病历 EasyCase",
        "updatedAt": UPDATED_AT,
        "patientFields": PATIENT_FIELDS,
        "hpiGuide": HPI_GUIDE,
        "aiPresets": AI_PRESETS,
        "templates": templates,
    }
    errors = validate(catalog)
    if errors:
        print("Catalog validation FAILED:")
        for e in errors:
            print("  -", e)
        raise SystemExit(1)
    return catalog


def main():
    catalog = build_catalog()
    text = json.dumps(catalog, ensure_ascii=False, indent=2) + "\n"
    targets = [
        ROOT / "shared" / "catalog" / "catalog.json",
        ROOT / "android" / "app" / "src" / "main" / "assets" / "catalog.json",
        ROOT / "windows" / "EasyCase" / "Assets" / "catalog.json",
    ]
    for target in targets:
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text, encoding="utf-8")
    print(f"OK: wrote catalog ({len(text.encode('utf-8'))} bytes) to {len(targets)} locations")

    # Shared legal terms (first-launch gate + in-app viewer on both clients).
    terms_src = ROOT / "shared" / "legal" / "terms.json"
    terms = json.loads(terms_src.read_text(encoding="utf-8"))
    for key in ("version", "title", "intro", "notice", "sections", "footer"):
        if not terms.get(key):
            raise SystemExit(f"terms.json missing {key}")
    if not all(s.get("heading") and s.get("paragraphs") for s in terms["sections"]):
        raise SystemExit("terms.json has an empty section")
    terms_targets = [
        ROOT / "android" / "app" / "src" / "main" / "assets" / "terms.json",
        ROOT / "windows" / "EasyCase" / "Assets" / "terms.json",
    ]
    terms_text = json.dumps(terms, ensure_ascii=False, indent=2) + "\n"
    for target in terms_targets:
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(terms_text, encoding="utf-8")
    print(f"OK: wrote terms v{terms['version']} ({len(terms['sections'])} sections) to {len(terms_targets)} locations")
    print(f"{'template':<16}{'sections':>9}{'fields':>8}{'required':>9}{'checklist':>10}{'redFlags':>9}")
    for t in catalog["templates"]:
        fields = [f for s in t["sections"] for f in s["fields"]]
        req = sum(1 for f in fields if f["required"])
        print(f"{t['id']:<16}{len(t['sections']):>9}{len(fields):>8}{req:>9}{len(t['checklist']):>10}{len(t['redFlags']):>9}")


if __name__ == "__main__":
    main()
