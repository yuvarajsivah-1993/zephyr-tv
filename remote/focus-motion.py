import asyncio
import sys
from pathlib import Path

from androidtvremote2 import AndroidTVRemote


async def main():
    folder = Path(__file__).resolve().parent
    remote = AndroidTVRemote(
        "OnePlus TV Remote", str(folder / "remote-cert.pem"),
        str(folder / "remote-key.pem"), sys.argv[1], enable_ime=False,
    )
    await asyncio.wait_for(remote.async_connect(), 10)
    try:
        for key in ("DPAD_RIGHT", "DPAD_RIGHT", "DPAD_LEFT", "DPAD_LEFT") * 4:
            remote.send_key_command(key)
            await asyncio.sleep(0.13)
        await asyncio.sleep(0.5)
    finally:
        remote.disconnect()


asyncio.run(main())
