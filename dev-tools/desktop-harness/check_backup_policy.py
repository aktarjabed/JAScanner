#!/usr/bin/env python3
"""Fail when JAScanner's explicit Android backup or transfer exclusions are missing."""
from pathlib import Path
from xml.etree import ElementTree as ET

main = Path(__file__).resolve().parents[2] / "app/src/main"
namespace = "{http://schemas.android.com/apk/res/android}"
manifest = ET.parse(main / "AndroidManifest.xml")
application = manifest.find("application")
assert application is not None
assert application.attrib[namespace + "allowBackup"] == "false"
assert application.attrib[namespace + "dataExtractionRules"] == "@xml/jascanner_data_extraction_rules"
domains = {"root", "file", "database", "sharedpref", "external", "device_root",
           "device_file", "device_database", "device_sharedpref"}
rules = ET.parse(main / "res/xml/jascanner_data_extraction_rules.xml").getroot()
assert rules.tag == "data-extraction-rules"
for channel in ("cloud-backup", "device-transfer"):
    sections = rules.findall(channel)
    assert len(sections) == 1, channel
    section = sections[0]
    assert all(rule.tag == "exclude" and rule.get("path") == "." for rule in section), channel
    assert {rule.get("domain") for rule in section} == domains, channel
print("PASS: backup disabled and private data excluded from both Android backup channels")
