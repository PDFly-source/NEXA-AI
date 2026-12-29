#!/usr/bin/env python3
"""Build a dual-ABI ONNX Runtime Android AAR compatible with Sherpa ONNX 2.0.4.

Sherpa bundles libonnxruntime.so 1.28.2. Maven ORT Android 1.28.0 ships a
JNI bridge requesting VERS_1.28.0. Keep Sherpa's 1.28.2 core runtime, and
relabel the small ORT JNI bridge's ELF version-needs entry to VERS_1.28.2.
Both supported ABIs are patched and validated; other ORT core libraries are
excluded from this AAR to avoid duplicate libonnxruntime.so packaging.
"""
import struct
import sys
import zipfile
from pathlib import Path

OLD = b"VERS_1.28.0"
NEW = b"VERS_1.28.2"
ABIS = ("arm64-v8a", "x86_64")
OUT = Path(__file__).resolve().parents[1] / "app" / "libs" / "onnxruntime-android-1.28.0-nexa.aar"


def elf_hash(name: bytes) -> int:
    value = 0
    for char in name:
        value = (value << 4) + char
        high = value & 0xF0000000
        if high:
            value ^= high >> 24
        value &= ~high
    return value & 0xFFFFFFFF


def relabel(so: bytes, abi: str) -> bytes:
    data = bytearray(so)
    assert data[:4] == bytes([0x7f]) + b"ELF" and data[4] == 2 and data[5] == 1, f"{abi}: expected ELF64 little-endian"
    section_offset, = struct.unpack_from("<Q", data, 0x28)
    entry_size, section_count = struct.unpack_from("<HH", data, 0x3A)
    sections = [
        struct.unpack_from("<IIQQQQIIQQ", data, section_offset + index * entry_size)
        for index in range(section_count)
    ]
    version_sections = [section for section in sections if section[1] == 0x6FFFFFFE]
    assert len(version_sections) == 1, f"{abi}: missing/ambiguous SHT_GNU_verneed"
    section = version_sections[0]
    offset, string_table_index, count = section[4], section[6], section[7]
    string_table_offset = sections[string_table_index][4]
    changed = 0
    position = offset
    for _ in range(count):
        _, auxiliary_count, _, auxiliary_offset, next_entry = struct.unpack_from("<HHIII", data, position)
        auxiliary_position = position + auxiliary_offset
        for _ in range(auxiliary_count):
            _, _, _, name_offset, next_auxiliary = struct.unpack_from("<IHHII", data, auxiliary_position)
            name_position = string_table_offset + name_offset
            if data[name_position:name_position + len(OLD) + 1] == OLD + bytes([0]):
                data[name_position:name_position + len(NEW)] = NEW
                struct.pack_into("<I", data, auxiliary_position, elf_hash(NEW))
                changed += 1
            auxiliary_position += next_auxiliary
        position += next_entry
    assert changed == 1, f"{abi}: expected one {OLD.decode()} verneed entry, found {changed}"
    assert OLD not in data, f"{abi}: old version marker remains"
    return bytes(data)


def main() -> None:
    if len(sys.argv) != 2:
        raise SystemExit("usage: make_ort_aar.py PATH/TO/onnxruntime-android-1.28.0.aar")
    source = Path(sys.argv[1])
    OUT.parent.mkdir(parents=True, exist_ok=True)
    patched = set()
    with zipfile.ZipFile(source) as original, zipfile.ZipFile(OUT, "w", zipfile.ZIP_DEFLATED) as output:
        for item in original.infolist():
            name = item.filename
            if name.startswith("jni/"):
                parts = name.split("/")
                if len(parts) != 3 or parts[1] not in ABIS or parts[2] != "libonnxruntime4j_jni.so":
                    continue
                output.writestr(item, relabel(original.read(item), parts[1]))
                patched.add(parts[1])
            else:
                output.writestr(item, original.read(item))
    assert patched == set(ABIS), f"expected JNI bridges for {ABIS}, found {sorted(patched)}"
    print(f"Created {OUT}; patched JNI bridge for {', '.join(sorted(patched))}")


if __name__ == "__main__":
    main()
