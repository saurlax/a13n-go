"""Run inside Debian. The Android activity owns the lifetime of stdin."""

import os
import platform
import subprocess
import sys
import threading
from pathlib import Path

key = sys.stdin.readline().strip()
if not key:
    sys.exit(1)


def stop_on_close():
    if not os.read(0, 1):
        shutdown.set()


shutdown = threading.Event()
threading.Thread(target=stop_on_close, daemon=True).start()


def run(*args):
    with subprocess.Popen(args, stdin=subprocess.DEVNULL) as child:
        if "webui" in args:
            print(f"A13N_GO_PID={child.pid}")
        while child.poll() is None:
            if shutdown.wait(0.25):
                child.terminate()
                try:
                    child.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    child.kill()
                sys.exit(0)
        if child.returncode:
            sys.exit(child.returncode)


print(f"Debian {Path('/etc/debian_version').read_text().strip()} / {platform.machine()}")
print(f"Python {platform.python_version()} · Checking Harness UI…")
run("uv", "pip", "install", "--python", sys.executable, "--no-cache", "--link-mode", "copy", "a13n-harness-ui==0.64.2")

import certifi
import pydantic_core
import pycrdt

os.environ.update(A13N_HARNESS_UI_API_KEY=key, SSL_CERT_FILE=certifi.where(), COLUMNS="200")
print("Starting Harness UI…")
run(
    sys.executable, "-u", "-m", "a13n_harness_ui", "--no-update-check", "webui",
    "--host", "127.0.0.1", "--port", os.environ["HUI_PORT"], "--no-share-computer",
)
