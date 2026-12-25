"""A stand-in for the GitHub CLI. Keeps secrets and variables in files and builds a signed dummy release."""
import base64, datetime, glob, json, os, subprocess, sys, zipfile

a = sys.argv[1:]
R = os.environ["FAKE_ROOT"]
line = " ".join(a)
open(os.path.join(R, "calls.log"), "a").write(line + "\n")


def path(kind, name):
    return os.path.join(R, kind + "_" + name)


def listing(kind):
    return [(os.path.basename(p)[len(kind) + 1:], open(p).read()) for p in glob.glob(os.path.join(R, kind + "_*"))]


if a[0] == "--version":
    print("gh fake")
elif a[:2] == ["auth", "status"]:
    pass
elif a[:2] == ["repo", "view"]:
    print("ADMIN")
elif a[:2] == ["secret", "list"]:
    for name, _ in listing("secret"):
        print(name + "\t2026-01-01")
elif a[:2] == ["secret", "set"]:
    open(path("secret", a[2]), "wb").write(sys.stdin.buffer.read())
elif a[:2] == ["secret", "delete"]:
    os.remove(path("secret", a[2]))
elif a[:2] == ["variable", "list"]:
    for name, value in listing("variable"):
        print(name + "\t" + value + "\t2026-01-01")
elif a[:2] == ["variable", "set"]:
    open(path("variable", a[2]), "w").write(a[a.index("--body") + 1])
elif a[0] == "api" and "commits/main" in line:
    print("a" * 40)
elif a[0] == "api" and "contents/" in line:
    print(base64.b64encode(open(os.environ.get("REL_YML", ".github/workflows/release.yml"), "rb").read()).decode())
elif a[0] == "api" and "-X" in a:
    pass
elif a[0] == "api":
    print(json.dumps({"artifacts": [{"id": 7, "name": "Spendza-release"}]}))
elif a[:2] == ["run", "list"] and "emulator.yml" in line:
    print(json.dumps([{"databaseId": 1, "status": "completed", "conclusion": "success"}]))
elif a[:2] == ["run", "list"]:
    now = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    print(json.dumps([{"databaseId": 2, "createdAt": now}]))
elif a[:2] == ["run", "download"]:
    sdk = os.environ["FAKE_SDK"]
    bt = sorted(glob.glob(os.path.join(sdk, "build-tools", "*")))[-1]
    jar = os.path.join(bt, "lib", "apksigner.jar")
    android = sorted(glob.glob(os.path.join(sdk, "platforms", "*", "android.jar")))[-1]
    ks = os.path.join(R, "home", "SpendzaSigning", "spendza-release.jks")
    apk, aab, manifest = (os.path.join(R, n) for n in ("d.apk", "d.aab", "AndroidManifest.xml"))
    open(manifest, "w").write('<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.spendza.app"><uses-sdk android:minSdkVersion="26"/></manifest>')
    quiet = subprocess.DEVNULL
    subprocess.check_call([os.path.join(bt, "aapt2.exe"), "link", "-I", android, "--manifest", manifest, "-o", apk], stdout=quiet)
    subprocess.check_call(["java", "-jar", jar, "sign", "--ks", ks, "--ks-pass", "pass:throwaway-pass-123",
                           "--min-sdk-version", "26", apk], stdout=quiet)
    with zipfile.ZipFile(aab, "w") as z:
        z.writestr("x.txt", "x")
    subprocess.check_call(["jarsigner", "-keystore", ks, "-storepass", "throwaway-pass-123", aab, "spendza"], stdout=quiet)
    env = dict(os.environ, SPENDZA_ARTIFACT_KEY=open(path("secret", "SPENDZA_ARTIFACT_KEY")).read())
    out = os.path.join(a[a.index("--dir") + 1], "Spendza-release.enc")
    subprocess.check_call([sys.executable, "scripts/package-release.py", apk, aab, jar, out], env=env)
    if os.environ.get("FAKE_TAMPER"):
        data = bytearray(open(out, "rb").read())
        data[len(data) // 2] ^= 1
        open(out, "wb").write(bytes(data))
