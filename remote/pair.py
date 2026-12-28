import asyncio
import getpass
import os
import sys
from pathlib import Path

from androidtvremote2 import AndroidTVRemote, InvalidAuth


async def main():
    host = sys.argv[1]
    os.umask(0o077)
    directory = Path(__file__).resolve().parent
    remote = AndroidTVRemote(
        "OnePlus TV Remote", str(directory / "remote-cert.pem"),
        str(directory / "remote-key.pem"), host, enable_ime=False,
    )
    needs_pairing = await remote.async_generate_cert_if_missing()
    if not needs_pairing:
        try:
            await asyncio.wait_for(remote.async_connect(), 12)
        except InvalidAuth:
            needs_pairing = True
    if needs_pairing:
        await asyncio.wait_for(remote.async_start_pairing(), 12)
        code = await asyncio.to_thread(getpass.getpass, "Enter the pairing code shown on the TV: ")
        await asyncio.wait_for(remote.async_finish_pairing(code.strip().upper()), 12)
        await asyncio.wait_for(remote.async_connect(), 12)
    print(f"Connected. Power state: {remote.is_on}. Volume: {remote.volume_info}.", flush=True)
    if "--test-volume" not in sys.argv[2:]:
        return

    volume = remote.volume_info
    if not remote.is_on or not volume or volume.get("muted"):
        print("Pairing verified by reading TV status.", flush=True)
        return
    level = volume["level"]
    if level < 1:
        print("Pairing verified by reading TV status. Volume is already at zero.", flush=True)
        return

    async def wait_for_level(expected):
        for _ in range(20):
            if remote.volume_info and remote.volume_info["level"] == expected:
                return True
            await asyncio.sleep(0.1)
        return False

    remote.send_key_command("VOLUME_DOWN")
    if not await wait_for_level(level - 1):
        print(f"The TV did not confirm a one-step volume change. Volume: {remote.volume_info}.", flush=True)
        return
    print(f"Verified volume down from {level} to {level - 1}.", flush=True)
    remote.send_key_command("VOLUME_UP")
    if await wait_for_level(level):
        print(f"Restored original volume: {level}.", flush=True)
    else:
        print(f"The TV did not confirm restoration. Volume: {remote.volume_info}.", flush=True)


asyncio.run(main())
