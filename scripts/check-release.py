#!/usr/bin/env python3
"""Structure and 16 KB page-size checks for a release APK or AAB."""
import struct, sys, zipfile

failed = False
for path in sys.argv[1:]:
    with zipfile.ZipFile(path) as z:
        names = set(z.namelist())
        need = (["BundleConfig.pb", "base/manifest/AndroidManifest.xml", "base/dex/classes.dex", "base/resources.pb"]
                if path.endswith(".aab") else ["AndroidManifest.xml", "classes.dex", "resources.arsc"])
        for n in need:
            if n not in names:
                print(f"::error::{path}: missing {n}"); failed = True
        libs = [n for n in names if n.endswith(".so") and ("arm64-v8a" in n or "x86_64" in n)]
        for n in libs:
            b = z.read(n)
            off = struct.unpack_from("<Q", b, 32)[0]
            size, count = struct.unpack_from("<HH", b, 54)
            aligns = [struct.unpack_from("<Q", b, off + i * size + 48)[0] for i in range(count)
                      if struct.unpack_from("<I", b, off + i * size)[0] == 1]
            if min(aligns) < 16384:
                print(f"::error::{path}: {n} is not 16 KB aligned"); failed = True
        print(f"{path}: structure checked, {len(libs)} 64-bit native libraries checked for 16 KB alignment")
sys.exit(1 if failed else 0)
