#!/usr/bin/env python3
"""Packs the signed APK and AAB into one encrypted file, so a public repository never holds a readable copy.
usage: package-release.py APK AAB APKSIGNER_JAR OUT_FILE   (one-time key in SPENDZA_ARTIFACT_KEY)
       package-release.py --open IN_FILE OUT_ZIP

File format: "SPZ1" | openssl enc output (AES-256-CBC, PBKDF2) | 32-byte HMAC-SHA256 of everything before it.
Encrypt-then-MAC: the tag is checked before anything is decrypted."""
import hashlib, hmac, io, os, subprocess, sys, zipfile

MAGIC = b"SPZ1"
TAG_LENGTH = 32
CIPHER = ["openssl", "enc", "-aes-256-cbc", "-pbkdf2", "-iter", "100000", "-md", "sha256",
          "-pass", "env:SPENDZA_ARTIFACT_KEY"]


def artifact_key():
    key = os.environ.get("SPENDZA_ARTIFACT_KEY", "")
    if len(key) < 32:
        sys.exit("SPENDZA_ARTIFACT_KEY is missing or too short")
    return key


def tag(data):
    # A separate MAC key derived from the one-time key, so encryption and authentication never share one.
    mac_key = hmac.new(artifact_key().encode(), b"spendza-artifact-mac-v1", hashlib.sha256).digest()
    return hmac.new(mac_key, data, hashlib.sha256).digest()


def seal(plain):
    artifact_key()
    body = MAGIC + subprocess.run(CIPHER + ["-salt"], input=plain, capture_output=True, check=True).stdout
    return body + tag(body)


def unseal(sealed):
    body, given = sealed[:-TAG_LENGTH], sealed[-TAG_LENGTH:]
    if len(sealed) < 68 or not body.startswith(MAGIC) or not hmac.compare_digest(tag(body), given):
        sys.exit("The release package failed authentication: damaged, altered, or wrong key.")
    return subprocess.run(CIPHER + ["-d"], input=body[len(MAGIC):], capture_output=True, check=True).stdout


def package(apk, aab, signer, out):
    artifact_key()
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
    with open(out, "wb") as f:
        f.write(seal(buf.getvalue()))


if __name__ == "__main__":
    if sys.argv[1:2] == ["--open"]:
        with open(sys.argv[2], "rb") as f:
            plain = unseal(f.read())
        with open(sys.argv[3], "wb") as f:
            f.write(plain)
    else:
        package(*sys.argv[1:5])
