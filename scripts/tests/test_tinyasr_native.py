import struct
import tempfile
import unittest
import zipfile
from pathlib import Path
import sys

SCRIPTS_DIR = Path(__file__).resolve().parents[1]
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

import check_tinyasr_native_apk as checker


def make_fake_elf64(align: int) -> bytes:
    header = bytearray(64)
    header[0:5] = b"\x7fELF\x02"
    header[5] = 1  # little-endian
    struct.pack_into("<Q", header, 32, 64)  # e_phoff
    struct.pack_into("<HH", header, 54, 56, 1)  # e_phentsize, e_phnum
    phdr = struct.pack("<IIQQQQQQ", 1, 5, 0, 0, 0, 128, 128, align)
    return bytes(header) + phdr


class TinyAsrNativeApkTest(unittest.TestCase):
    def test_valid_16k_elf_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            apk = Path(tmp) / "app-universal-debug.apk"
            with zipfile.ZipFile(apk, "w") as zf:
                zf.writestr("lib/arm64-v8a/libtinyasr_jni.so", make_fake_elf64(16384))
                zf.writestr("lib/x86_64/libtinyasr_jni.so", make_fake_elf64(16384))
            checker.check_apk(str(apk))

    def test_4k_elf_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            apk = Path(tmp) / "app-arm64-debug.apk"
            with zipfile.ZipFile(apk, "w") as zf:
                zf.writestr("lib/arm64-v8a/libtinyasr_jni.so", make_fake_elf64(4096))
            with self.assertRaises(ValueError):
                checker.check_apk(str(apk))

    def test_missing_tinyasr_so_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            apk = Path(tmp) / "app-arm64-debug.apk"
            with zipfile.ZipFile(apk, "w") as zf:
                zf.writestr("lib/arm64-v8a/libsherpa-onnx-jni.so", make_fake_elf64(16384))
            with self.assertRaises(ValueError):
                checker.check_apk(str(apk))


if __name__ == "__main__":
    unittest.main()
