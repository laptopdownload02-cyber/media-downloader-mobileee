"""Package a pinned, pure-Python gallery-dl runtime for Android at build time."""
import os
import pathlib
import subprocess
import sys
import tempfile
import zipfile

REQUIREMENTS = [
    "gallery-dl==1.30.10", "requests==2.32.4", "urllib3==2.2.3",
    "certifi==2025.1.31", "idna==3.10", "charset-normalizer==3.4.1",
]

def main():
    output = pathlib.Path(sys.argv[1]).resolve()
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        target = pathlib.Path(tmp) / "packages"
        subprocess.check_call([sys.executable, "-m", "pip", "install", "--disable-pip-version-check",
            "--no-compile", "--no-deps", "--only-binary=:all:", "--platform", "any",
            "--implementation", "py", "--abi", "none", "--target", str(target), *REQUIREMENTS])
        env = dict(os.environ, PYTHONPATH=str(target))
        subprocess.check_call([sys.executable, "-m", "gallery_dl", "--version"], env=env)
        temp = output.with_suffix(".tmp")
        with zipfile.ZipFile(temp, "w", zipfile.ZIP_DEFLATED, compresslevel=8) as archive:
            for p in sorted(target.rglob("*")):
                if p.is_file() and "__pycache__" not in p.parts and p.suffix not in {".pyc", ".so", ".pyd"}:
                    archive.write(p, p.relative_to(target).as_posix())
        temp.replace(output)

if __name__ == "__main__":
    main()
