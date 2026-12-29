"""Run inside Debian. The Android activity owns the lifetime of stdin."""

import os
import platform
import runpy
import signal
import sys
import sysconfig
import threading
from pathlib import Path

key = sys.stdin.readline().strip()
if not key:
    sys.exit(1)

# Keep the original stdin pipe for activity-owned shutdown while detaching fd 0 for HUI.
_shutdown_fd = os.dup(0)
_devnull = os.open(os.devnull, os.O_RDONLY)
os.dup2(_devnull, 0)
os.close(_devnull)


def stop_on_close():
    try:
        while os.read(_shutdown_fd, 1):
            pass
    except OSError:
        pass
    try:
        os.kill(os.getpid(), signal.SIGTERM)
    except OSError:
        pass
    threading.Timer(8.0, lambda: os._exit(0)).start()


threading.Thread(target=stop_on_close, daemon=True).start()

print(f"Debian {Path('/etc/debian_version').read_text().strip()} / {platform.machine()}", flush=True)
import certifi

os.environ.update(A13N_HARNESS_UI_API_KEY=key, SSL_CERT_FILE=certifi.where(), COLUMNS="200")
# The offline uv install places wheel scripts under its --target directory.
os.environ["MONTY_BIN"] = str(Path(sysconfig.get_path("purelib")) / "bin" / "monty")
print(f"A13N_GO_PID={os.getpid()}", flush=True)
print("Starting Harness UI…", flush=True)
sys.argv = [
    "a13n_harness_ui", "--no-update-check", "webui",
    "--host", "127.0.0.1", "--port", os.environ["HUI_PORT"], "--no-share-computer",
]
runpy.run_module("a13n_harness_ui", run_name="__main__")

