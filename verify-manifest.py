#!/usr/bin/env python3
"""Verifikasi manifest hasil build AI G (v1.7.13+).

Memeriksa APK (bukan source) lewat `aapt2 dump xmltree`:
  (a) ada elemen <activity> bernama .SlotActivity (atau FQCN-nya);
  (b) SETIAP <activity-alias> punya targetActivity yang cocok dengan
      satu <activity> yang dideklarasikan;
  (c) tidak ada nama activity/alias ganda, dan tidak ada tabrakan
      nama antara activity dan alias.

Juga menjalankan `unzip -t` (integritas zip) dan `apksigner verify`.

Pemakaian:  python3 verify-manifest.py <apk> [<apk> ...]
Keluar 0 bila semua cek lolos di semua APK, 1 bila ada yang gagal.

Ditulis untuk bug v1.7.12: 49 activity-alias menarget .SlotActivity
tapi deklarasi <activity> .SlotActivity-nya hilang dari manifest,
sehingga package installer Android menolak APK ("problem parsing
the package") — sesuatu yang TIDAK ditangkap `aapt2 dump badging`
maupun `apksigner verify`.
"""
import re
import subprocess
import sys
import os

AAPT2 = "/home/hatch/Android/Sdk/build-tools/36.0.0/aapt2"
APKSIGNER = "/home/hatch/Android/Sdk/build-tools/36.0.0/apksigner"

ELEMENT_RE = re.compile(r"^\s*E: (\S+)")
ATTR_RE = re.compile(
    r'^\s+A: (?:http://schemas\.android\.com/apk/res/android:)?'
    r'(name|targetActivity)\(0x[0-9a-f]+\)="([^"]*)"')


def run(cmd):
    p = subprocess.run(cmd, capture_output=True, text=True)
    return p.returncode, p.stdout, p.stderr


def package_name(apk):
    rc, out, _ = run([AAPT2, "dump", "badging", apk])
    m = re.search(r"^package: name='([^']+)'", out, re.M)
    return m.group(1) if m else None


def normalize(name, pkg):
    """'.SlotActivity' -> 'com.muse.web.SlotActivity'; FQCN dibiarkan."""
    if name.startswith("."):
        return pkg + name
    if "." not in name:
        return pkg + "." + name
    return name


def parse_manifest(apk):
    rc, out, err = run([AAPT2, "dump", "xmltree", apk, "--file",
                        "AndroidManifest.xml"])
    if rc != 0:
        raise RuntimeError(f"aapt2 dump xmltree gagal ({apk}): {err.strip()}")
    activities = []   # [(fqcn, line_no)]
    aliases = []      # [(fqcn, target_fqcn)]
    current = None
    current_attrs = {}
    pkg = package_name(apk) or "com.muse.web"

    def flush():
        if current == "activity" and "name" in current_attrs:
            activities.append(normalize(current_attrs["name"], pkg))
        elif current == "activity-alias" and "name" in current_attrs:
            target = current_attrs.get("targetActivity")
            aliases.append((normalize(current_attrs["name"], pkg),
                            normalize(target, pkg) if target else None))

    for line in out.splitlines():
        m = ELEMENT_RE.match(line)
        if m:
            flush()
            current = m.group(1)
            current_attrs = {}
            continue
        m = ATTR_RE.match(line)
        if m and current in ("activity", "activity-alias"):
            current_attrs[m.group(1)] = m.group(2)
    flush()
    return pkg, activities, aliases


def check_apk(apk):
    problems = []
    print(f"\n=== {apk} ===")
    if not os.path.exists(apk):
        print("  GAGAL: file tidak ada")
        return False
    pkg, activities, aliases = parse_manifest(apk)
    print(f"  package: {pkg}")
    print(f"  <activity>: {len(activities)} deklarasi")
    print(f"  <activity-alias>: {len(aliases)} alias")

    # (a) .SlotActivity dideklarasikan. Catatan: nama class di manifest
    # hasil merge memakai namespace (com.muse.web), BUKAN applicationId
    # flavor (com.muse.web.sep) — jadi cocokkan nama pendeknya.
    slot_names = [n for n in activities if n.split(".")[-1] == "SlotActivity"]
    if slot_names:
        print(f"  [OK] (a) {slot_names[0]} dideklarasikan sebagai <activity>")
    else:
        problems.append("(a) SlotActivity TIDAK dideklarasikan sebagai <activity>")
        print("  [GAGAL] (a) SlotActivity TIDAK dideklarasikan sebagai <activity>")

    # (b) setiap alias target-nya resolve ke <activity>
    declared = set(activities)
    unresolved = [(a, t) for a, t in aliases if t is None or t not in declared]
    if not unresolved:
        print(f"  [OK] (b) semua {len(aliases)} alias targetActivity-nya "
              f"resolve ke <activity> yang dideklarasikan")
    else:
        for a, t in unresolved:
            problems.append(f"(b) alias {a} target {t} tidak resolve")
            print(f"  [GAGAL] (b) alias {a} -> target {t} TIDAK resolve")

    # (c) tidak ada nama ganda / tabrakan
    dup_act = {n for n in activities if activities.count(n) > 1}
    dup_alias = {n for n, _ in aliases
                 if sum(1 for a, _ in aliases if a == n) > 1}
    clash = set(activities) & {a for a, _ in aliases}
    if not dup_act and not dup_alias and not clash:
        print("  [OK] (c) tidak ada nama activity/alias ganda, "
              "tidak ada tabrakan activity vs alias")
    else:
        if dup_act:
            problems.append(f"(c) activity ganda: {sorted(dup_act)}")
            print(f"  [GAGAL] (c) activity ganda: {sorted(dup_act)}")
        if dup_alias:
            problems.append(f"(c) alias ganda: {sorted(dup_alias)}")
            print(f"  [GAGAL] (c) alias ganda: {sorted(dup_alias)}")
        if clash:
            problems.append(f"(c) tabrakan activity/alias: {sorted(clash)}")
            print(f"  [GAGAL] (c) tabrakan activity/alias: {sorted(clash)}")

    # integritas zip
    rc, out, err = run(["unzip", "-t", apk])
    if rc == 0:
        print("  [OK] unzip -t: tidak ada error")
    else:
        problems.append("unzip -t gagal")
        print(f"  [GAGAL] unzip -t: {err.strip()[:200]}")

    # apksigner verify
    rc, out, err = run([APKSIGNER, "verify", apk])
    if rc == 0:
        print("  [OK] apksigner verify: lolos")
    else:
        problems.append("apksigner verify gagal")
        print(f"  [GAGAL] apksigner verify: {(out + err).strip()[:200]}")

    return not problems


def main():
    apks = sys.argv[1:]
    if not apks:
        print(__doc__)
        sys.exit(2)
    ok = True
    for apk in apks:
        try:
            if not check_apk(apk):
                ok = False
        except Exception as e:  # noqa: BLE001 - laporkan apa adanya
            print(f"\n=== {apk} ===\n  GAGAL: {e}")
            ok = False
    print("\nHASIL AKHIR:", "SEMUA CEK LOLOS" if ok else "ADA CEK GAGAL")
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
