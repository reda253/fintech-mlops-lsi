"""Retry only a rate-limited Maven wrapper distribution download in CI builds."""
from collections import deque
import re
import subprocess
import sys
import time


MAVEN_DOWNLOAD = re.compile(
    r"wget: Failed to fetch https://repo\.maven\.apache\.org/maven2/"
    r"org/apache/maven/apache-maven/([0-9.]+)/apache-maven-\1-bin\.zip(?:\s|$)"
)
HTTP_429 = re.compile(r"wget: server returned error: HTTP/[0-9.]+ 429 Too Many Requests")


def build_once(command):
    """Keep Docker's output visible, retaining only a bounded diagnostic tail."""
    tail = deque(maxlen=200)
    with subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                          text=True, encoding="utf-8", errors="replace") as process:
        for line in process.stdout:
            print(line, end="", flush=True)
            tail.append(line[:8192])
        return process.wait(), "".join(tail)


def build(command, runner=build_once, sleep=time.sleep):
    if command[:2] != ["docker", "build"]:
        raise ValueError("Only a docker build command is supported")
    for attempt in range(3):
        code, output = runner(command)
        if code == 0:
            return 0
        # Both signatures must occur together before Maven could start its tests.
        if not (HTTP_429.search(output) and MAVEN_DOWNLOAD.search(output)):
            return code
        if attempt == 2:
            return code
        delay = (10, 30)[attempt]
        print(f"Maven distribution download HTTP 429; retry {attempt + 2}/3 "
              f"in {delay}s. All build and scan gates remain enabled.", flush=True)
        sleep(delay)
    raise AssertionError("Unreachable")


if __name__ == "__main__":
    arguments = sys.argv[1:]
    if arguments[:1] == ["--"]:
        arguments = arguments[1:]
    raise SystemExit(build(arguments))
