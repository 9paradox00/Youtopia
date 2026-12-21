"""repack.py in.apk out.apk: strips the native libraries and compresses everything harder. The result is unsigned."""
import os
import subprocess
import sys
import tempfile
import zipfile

with zipfile.ZipFile(sys.argv[1]) as source, zipfile.ZipFile(sys.argv[2], "w") as target:
    for entry in source.infolist():
        name = entry.filename
        if name.startswith("META-INF/") and name.rsplit(".", 1)[-1] in ("SF", "RSA", "MF"):
            continue
        data = source.read(entry)
        if name.endswith(".so"):
            with tempfile.TemporaryDirectory() as folder:
                library = os.path.join(folder, "library.so")
                with open(library, "wb") as file:
                    file.write(data)
                subprocess.run(["llvm-strip", "--strip-unneeded", library], check=True)
                with open(library, "rb") as file:
                    data = file.read()
        target.writestr(zipfile.ZipInfo(name), data, entry.compress_type, 9)
