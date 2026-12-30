#!/usr/bin/env python3
"""Verify shipped libtinyasr_jni.so ABI presence and 16-KiB ELF LOAD alignment in APKs."""
import struct
import sys
import zipfile


def verify_elf(data: bytes, label: str) -> None:
    if data[:5] != b"\x7fELF\x02" or data[5] != 1:
        raise ValueError(f"{label}: expected little-endian ELF64")
    phoff = struct.unpack_from("<Q", data, 32)[0]
    entsize, count = struct.unpack_from("<HH", data, 54)
    if entsize < 56 or not count:
        raise ValueError(f"{label}: missing program headers")
    loads = 0
    for i in range(count):
        offset = phoff + i * entsize
        kind, _flags, fileoff, vaddr, _paddr, _filesz, _memsz, align = struct.unpack_from(
            "<IIQQQQQQ", data, offset
        )
        if kind == 1:
            loads += 1
            if align < 16384 or (vaddr - fileoff) % 16384 != 0:
                raise ValueError(f"{label}: LOAD is not 16-KiB compatible")
    if not loads:
        raise ValueError(f"{label}: no LOAD segments")


def check_apk(apk_path: str) -> None:
    with zipfile.ZipFile(apk_path) as apk:
        names = set(apk.namelist())
        abis = sorted(
            {n.split("/")[1] for n in names if n.startswith("lib/") and n.endswith(".so")}
        )
        if not abis:
            raise ValueError(f"{apk_path}: no native libraries found")
        for abi in abis:
            if abi not in ("arm64-v8a", "x86_64"):
                continue
            member = f"lib/{abi}/libtinyasr_jni.so"
            if member not in names:
                raise ValueError(f"{apk_path}: missing {member}")
            verify_elf(apk.read(member), f"{apk_path}!{member}")
            print(f"{apk_path} [{abi}]: libtinyasr_jni.so present, 16-KiB ELF LOAD verified")


if __name__ == "__main__":
    if len(sys.argv) < 2:
        raise SystemExit("Usage: check_tinyasr_native_apk.py <apk> [<apk> ...]")
    for path in sys.argv[1:]:
        check_apk(path)
