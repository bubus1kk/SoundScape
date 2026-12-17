"""Warm the UTP artifact cache only. Never rerun builds or tests."""
import re
import subprocess
import time
from email.utils import parsedate_to_datetime
from math import ceil


def delay(log):
    # Require a repository response, not a status code in unrelated output.
    if not re.search(r"Received status code (429|502|503|504) from server", log):
        return None
    header = re.search(r"Retry-After:\s*([^\r\n]+)", log, re.I)
    if not header:
        return 30
    value = header[1].strip()
    try:
        seconds = int(value) if value.isdecimal() else ceil(parsedate_to_datetime(value).timestamp() - time.time())
    except (ValueError, TypeError, OverflowError):
        return None
    # Fail instead of retrying earlier than the repository allows.
    return max(30, seconds) if seconds <= 120 else None


if __name__ == "__main__":
    for attempt in range(2):
        result = subprocess.run(
            ["sh", "./gradlew", ":app:prepareInstrumentationHost", "--no-daemon"],
            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
        )
        print(result.stdout, flush=True)
        if not result.returncode:
            break
        seconds = delay(result.stdout)
        if attempt or seconds is None:
            raise SystemExit(result.returncode)
        print(f"Repository unavailable, retrying UTP resolution once in {seconds}s", flush=True)
        time.sleep(seconds)
