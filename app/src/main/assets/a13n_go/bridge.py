"""One local, bounded request per connection. Inputs are never replayed."""

import asyncio
import json
import os

_address = "\0" + os.environ.pop("A13N_GO_SOCKET")


async def request(module, run_id, method, **args):
    message = json.dumps({"module": module, "run": run_id, "method": method, "args": args}).encode()
    if len(message) > 16384:
        return {"error": "Request too large"}
    try:
        async with asyncio.timeout(55):
            reader, writer = await asyncio.open_unix_connection(_address, limit=2 * 1024 * 1024 if method == "screenshot" else 262144)
            try:
                writer.write(len(message).to_bytes(4, "big") + message)
                await writer.drain()
                return json.loads(await reader.readuntil(b"\n"))
            finally:
                writer.close()
    except (OSError, asyncio.IncompleteReadError):
        return {"error": "Android connection lost. Outcome unknown. Do not repeat inputs."}


async def open_voice(run_id, model, playback):
    message = json.dumps({
        "module": "voice", "run": run_id,
        "input": model.audio_input_sample_rate,
        "output": model.audio_output_sample_rate if playback else 0,
    }).encode()
    reader, writer = await asyncio.open_unix_connection(_address)
    writer.write(len(message).to_bytes(4, "big") + message)
    return reader, writer
