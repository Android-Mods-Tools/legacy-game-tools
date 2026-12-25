#!/usr/bin/env python3
"""ゲームや端末を必要としないネイティブの単体試験を実行する。"""

import os
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parent.parent


def main():
    compiler = os.environ.get("CXX") or shutil.which("clang++") or shutil.which("g++")
    if compiler is None:
        raise RuntimeError("A C++20 compiler is required")
    with tempfile.TemporaryDirectory(prefix="legacy-native-") as folder:
        for source in sorted((ROOT / "tests").glob("*_test.cpp")):
            binary = Path(folder) / source.stem
            subprocess.run(
                [compiler, "-std=c++20", "-Wall", "-Wextra", "-Werror", source, "-o", binary],
                check=True,
            )
            subprocess.run([binary], check=True)
            print(f"{source.stem}: passed")


if __name__ == "__main__":
    main()
