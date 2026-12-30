#!/usr/bin/env python3
"""Build libtinyasr_jni.so for Android ABIs (arm64-v8a, x86_64) from vendored third_party/tinyasr.

Uses zero external Rust crates and produces 16-KiB ELF LOAD-aligned JNI libraries
compatible with Android 15+ devices and FrameNest's zipalign -P 16 release checks.
"""
import argparse
import os
from pathlib import Path
import shutil
import struct
import subprocess
import sys

REPO_ROOT = Path(__file__).resolve().parents[1]
TINYASR_DIR = REPO_ROOT / "third_party" / "tinyasr"
JNI_SRC = REPO_ROOT / "app" / "src" / "main" / "cpp" / "tinyasr" / "tinyasr_jni.c"
DEFAULT_OUT_DIR = REPO_ROOT / "app" / "build" / "tinyasr-jniLibs"
DEFAULT_NDK_VERSION = "28.2.13676358"
MIN_SDK = 26

ABI_TARGETS = {
    "arm64-v8a": ("aarch64-linux-android", "aarch64-linux-android26-clang"),
    "x86_64": ("x86_64-linux-android", "x86_64-linux-android26-clang"),
}


def verify_elf_16k(path: Path) -> None:
    data = path.read_bytes()
    if data[:5] != b"\x7fELF\x02" or data[5] != 1:
        raise ValueError(f"{path}: expected little-endian ELF64")
    phoff = struct.unpack_from("<Q", data, 32)[0]
    entsize, count = struct.unpack_from("<HH", data, 54)
    if entsize < 56 or not count:
        raise ValueError(f"{path}: missing program headers")
    loads = 0
    for i in range(count):
        offset = phoff + i * entsize
        kind, _flags, fileoff, vaddr, _paddr, _filesz, _memsz, align = struct.unpack_from(
            "<IIQQQQQQ", data, offset
        )
        if kind == 1:
            loads += 1
            if align < 16384 or (vaddr - fileoff) % 16384 != 0:
                raise ValueError(
                    f"{path}: LOAD segment {i} is not 16-KiB aligned (align={align}, vaddr={vaddr}, fileoff={fileoff})"
                )
    if not loads:
        raise ValueError(f"{path}: no LOAD segments")


def is_valid_ndk(path: Path) -> bool:
    return (path / "toolchains" / "llvm" / "prebuilt").is_dir()


def find_ndk(explicit: str | None) -> Path:
    candidates: list[Path] = []
    if explicit:
        candidates.append(Path(explicit))
    for env_var in ("ANDROID_NDK_HOME", "ANDROID_NDK_ROOT", "NDK_HOME"):
        val = os.environ.get(env_var)
        if val:
            candidates.append(Path(val))
    sdk_roots: list[Path] = []
    for sdk_var in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        val = os.environ.get(sdk_var)
        if val:
            sdk_roots.append(Path(val))
    sdk_roots.append(Path("/usr/local/lib/android/sdk"))

    for sdk in sdk_roots:
        candidates.append(sdk / "ndk" / DEFAULT_NDK_VERSION)
        ndk_parent = sdk / "ndk"
        if ndk_parent.is_dir():
            for child in sorted(ndk_parent.iterdir(), reverse=True):
                if child.is_dir():
                    candidates.append(child)
        candidates.append(sdk / "ndk-bundle")

    for cand in candidates:
        if is_valid_ndk(cand):
            return cand

    # Last resort: install pinned NDK if sdkmanager is available.
    sdkmanager = shutil.which("sdkmanager")
    if sdkmanager:
        print(f"NDK not found; installing ndk;{DEFAULT_NDK_VERSION} via sdkmanager...", flush=True)
        subprocess.run(
            [sdkmanager, "--install", f"ndk;{DEFAULT_NDK_VERSION}"],
            input=b"",
            check=True,
        )
        for sdk in sdk_roots:
            cand = sdk / "ndk" / DEFAULT_NDK_VERSION
            if is_valid_ndk(cand):
                return cand

    raise FileNotFoundError(
        f"Android NDK not found (checked {candidates}). Set ANDROID_NDK_HOME or install ndk;{DEFAULT_NDK_VERSION}."
    )


def find_host_prebuilt(ndk: Path) -> Path:
    prebuilt = ndk / "toolchains" / "llvm" / "prebuilt"
    for name in ("linux-x86_64", "darwin-x86_64", "darwin-arm64"):
        d = prebuilt / name
        if d.is_dir():
            return d
    raise FileNotFoundError(f"No LLVM prebuilt toolchain found under {prebuilt}")


def run(cmd: list[str], cwd: Path | None = None, env: dict[str, str] | None = None) -> None:
    print("+", " ".join(cmd), flush=True)
    subprocess.run(cmd, cwd=cwd, env=env, check=True)


def ensure_rust_targets(abis: list[str]) -> None:
    targets = [ABI_TARGETS[abi][0] for abi in abis]
    rustup = shutil.which("rustup")
    if not rustup:
        return
    # Check rustc version (tinyasr uses Rust edition 2024, requiring >= 1.85).
    ver_ok = False
    try:
        out = subprocess.check_output(["rustc", "--version"], text=True).strip()
        parts = out.split()
        if len(parts) >= 2:
            major_minor = parts[1].split(".")[:2]
            if (int(major_minor[0]), int(major_minor[1])) >= (1, 85):
                ver_ok = True
    except Exception:
        ver_ok = False
    if not ver_ok:
        run([rustup, "toolchain", "install", "stable", "--profile", "minimal",
             "--target", *targets])
        run([rustup, "default", "stable"])
    else:
        run([rustup, "target", "add", *targets])


def build_abi(abi: str, ndk: Path, out_dir: Path) -> Path:
    rust_target, clang_name = ABI_TARGETS[abi]
    toolchain_bin = find_host_prebuilt(ndk) / "bin"
    clang = toolchain_bin / clang_name
    llvm_strip = toolchain_bin / "llvm-strip"
    if not clang.is_file():
        raise FileNotFoundError(f"NDK clang not found: {clang}")

    cargo_env = os.environ.copy()
    target_env_key = rust_target.upper().replace("-", "_")
    cargo_env[f"CARGO_TARGET_{target_env_key}_LINKER"] = str(clang)
    cargo_env[f"CC_{rust_target.replace('-', '_')}"] = str(clang)
    cargo_env["RUSTFLAGS"] = "-C force-frame-pointers=yes"

    run(
        [
            "cargo",
            "build",
            "--manifest-path",
            str(TINYASR_DIR / "Cargo.toml"),
            "--release",
            "--features",
            "c-api",
            "--target",
            rust_target,
        ],
        env=cargo_env,
    )

    staticlib = TINYASR_DIR / "target" / rust_target / "release" / "libtinyasr.a"
    if not staticlib.is_file():
        raise FileNotFoundError(f"Expected Rust staticlib not found: {staticlib}")

    abi_out = out_dir / abi
    abi_out.mkdir(parents=True, exist_ok=True)
    so_path = abi_out / "libtinyasr_jni.so"

    run(
        [
            str(clang),
            "-O3",
            "-fPIC",
            "-Wall",
            "-Wextra",
            "-Werror",
            f"-I{TINYASR_DIR / 'include'}",
            "-shared",
            str(JNI_SRC),
            str(staticlib),
            "-Wl,-z,max-page-size=16384",
            "-Wl,--exclude-libs,ALL",
            "-Wl,--gc-sections",
            "-lm",
            "-ldl",
            "-llog",
            "-o",
            str(so_path),
        ]
    )

    if llvm_strip.is_file():
        run([str(llvm_strip), "--strip-unneeded", str(so_path)])

    verify_elf_16k(so_path)
    print(f"Built & verified 16-KiB ELF: {so_path} ({so_path.stat().st_size:,} bytes)", flush=True)
    return so_path


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ndk", help="Explicit Android NDK directory")
    parser.add_argument("--out-dir", type=Path, default=DEFAULT_OUT_DIR)
    parser.add_argument(
        "--abis",
        nargs="+",
        choices=sorted(ABI_TARGETS),
        default=["arm64-v8a", "x86_64"],
    )
    args = parser.parse_args()

    ensure_rust_targets(args.abis)
    ndk = find_ndk(args.ndk)
    print(f"Using Android NDK: {ndk}", flush=True)
    for abi in args.abis:
        build_abi(abi, ndk, args.out_dir)
    return 0


if __name__ == "__main__":
    sys.exit(main())
