"""Build the embedded Tailscale libraries and their third-party notices."""

import os
from pathlib import Path
import platform
import shutil
import subprocess
import sys
import tempfile

HERE = Path(__file__).resolve().parent
NDK_VERSION = "29.0.14206865"
TARGETS = {
    "arm64-v8a": ("arm64", "aarch64-linux-android"),
    "armeabi-v7a": ("arm", "armv7a-linux-androideabi"),
    "x86_64": ("amd64", "x86_64-linux-android"),
    "x86": ("386", "i686-linux-android"),
}
FLAGS = ["-tags=ts_omit_logtail", "-mod=readonly", "-buildvcs=false"]
MODULES = "{{if .Module}}{{if not .Module.Main}}{{.Module.Path}}@{{.Module.Version}}|{{.Module.Dir}}{{end}}{{end}}"


def compiler_directory(env):
    ndk = env.get("ANDROID_NDK_HOME")
    if not ndk:
        sdk = env.get("ANDROID_HOME") or env.get("ANDROID_SDK_ROOT")
        if not sdk:
            raise SystemExit("Set ANDROID_NDK_HOME or ANDROID_HOME to an Android development kit.")
        ndk = Path(sdk) / "ndk" / NDK_VERSION
    host = platform.system().lower()
    tools = Path(ndk) / "toolchains/llvm/prebuilt" / f"{host}-x86_64" / "bin"
    if not tools.is_dir():
        raise SystemExit(f"Android NDK toolchain not found in {tools}. Check ANDROID_NDK_HOME.")
    return tools


def write_notices(output, modules):
    notices = output / "assets" / "TSNET_NOTICES.txt"
    notices.parent.mkdir(exist_ok=True, parents=True)
    with notices.open("w", encoding="utf-8", newline="\n") as out:
        for name, path in sorted(modules.items()):
            docs = [
                p for p in sorted(path.iterdir())
                if p.is_file() and p.name.lower().startswith(("license", "copying", "notice"))
            ]
            if not docs:
                raise RuntimeError(f"No license or notice found for {name}")
            out.write(f"\n=== {name} ===\n")
            for doc in docs:
                out.write(doc.read_text(encoding="utf-8", errors="replace") + "\n")


def build(output, abis):
    base = dict(os.environ, GOOS="android", CGO_ENABLED="1", GOWORK="off")
    base.setdefault("GOMAXPROCS", "4")
    base.setdefault("GOARM", "7")
    tools = compiler_directory(base)
    go_root = subprocess.check_output(["go", "env", "GOROOT"], text=True, env=base, cwd=HERE)
    modules = {"Go runtime": Path(go_root.strip())}
    for abi in abis:
        arch, triple = TARGETS[abi]
        cc = tools / (f"{triple}25-clang" + (".cmd" if os.name == "nt" else ""))
        env = dict(base, GOARCH=arch, CC=str(cc))
        dest = output / "jniLibs" / abi / "libarchts.so"
        dest.parent.mkdir(exist_ok=True, parents=True)
        # Keep the generated C header outside the Android packaging directory.
        with tempfile.TemporaryDirectory(prefix="arch-jni-") as tmp:
            library = Path(tmp) / dest.name
            subprocess.run(
                ["go", "build", *FLAGS, "-trimpath", "-buildmode=c-shared",
                 "-ldflags=-s -w -extldflags=-Wl,-z,max-page-size=16384", "-o", str(library), "."],
                cwd=HERE, env=env, check=True,
            )
            shutil.copyfile(library, dest)
        deps = subprocess.check_output(
            ["go", "list", *FLAGS, "-deps", "-f", MODULES, "."], cwd=HERE, env=env, text=True,
        )
        for line in deps.splitlines():
            if "|" in line:
                name, path = line.split("|", 1)
                modules[name] = Path(path)
    write_notices(output, modules)


if __name__ == "__main__":
    build(Path(sys.argv[1]).resolve(), sys.argv[2:] or ["arm64-v8a", "armeabi-v7a"])
