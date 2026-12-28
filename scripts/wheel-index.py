"""Select one Linux ARM64 wheel per package from uv's target-specific lock."""

import re
import sys
import tomllib
from pathlib import Path
from urllib.parse import urlsplit


def preference(wheel):
    filename = wheel["url"].rsplit("/", 1)[1]
    _, interpreter, abi, platform = filename.rsplit("-", 3)
    glibc = max((int(n) for n in re.findall(r"manylinux_2_(\d+)_", platform)), default=0)
    return interpreter == "cp313", abi == "abi3", glibc, filename


packages = tomllib.loads(Path(sys.argv[1]).read_text())["packages"]
for package in sorted(packages, key=lambda p: (p["name"] != "uv", p["name"])):
    wheel = max(package["wheels"], key=preference)
    url = urlsplit(wheel["url"])
    if url.netloc != "files.pythonhosted.org" or not url.path.startswith("/packages/"):
        raise ValueError(f"Unexpected wheel source for {package['name']}")
    print(package["name"], wheel["size"], wheel["hashes"]["sha256"], url.path[1:])
