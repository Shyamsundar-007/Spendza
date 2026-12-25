#!/usr/bin/env python3
"""Packs the signed APK and AAB into one encrypted file, so a public repository never holds a readable copy.
usage: package-release.py APK AAB APKSIGNER_JAR OUT_FILE   (passphrase in SPENDZA_ARTIFACT_KEY)"""
import hashlib, io, os, subprocess, sys, zipfile

apk, aab, signer, out = sys.argv[1:5]
if len(os.environ.get("SPENDZA_ARTIFACT_KEY", "")) < 32:
    sys.exit("SPENDZA_ARTIFACT_KEY is missing or too short")
files = {"Spendza-release.apk": apk, "Spendza-release.aab": aab}
buf = io.BytesIO()
with zipfile.ZipFile(buf, "w") as z:
    sums = ""
    for name, path in files.items():
        data = open(path, "rb").read()
        sums += f"{hashlib.sha256(data).hexdigest()}  {name}\n"
        z.writestr(name, data)
    z.writestr("SHA256SUMS-release.txt", sums)
    z.write(signer, "apksigner.jar")
subprocess.run(["openssl", "enc", "-aes-256-cbc", "-pbkdf2", "-iter", "100000", "-md", "sha256", "-salt",
                "-pass", "env:SPENDZA_ARTIFACT_KEY", "-out", out], input=buf.getvalue(), check=True)
