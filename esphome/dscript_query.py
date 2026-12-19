#!/usr/bin/env python3
"""Read version and IP of a dScript board through the TCP port of the ESP32-S3.

Read only: sends nothing but the commands GET_VER and GET_IP of the dScript IDE.

    python dscript_query.py 192.168.28.50
    python dscript_query.py 192.168.28.50 --port 8899 --count 200
"""
import argparse
import socket
import statistics
import sys
import time

PREFIX = b"{dScript Cmd}"
GET_VER = 1
GET_IP = 14
MODULES = {30: "dS3484", 31: "dS1242", 34: "dS2824", 35: "dS378", 36: "TCP184", 42: "dS2832"}


def query(sock, command, length):
    """Send one command and return exactly `length` bytes of the answer."""
    sock.sendall(PREFIX + bytes([command]))
    data = b""
    while len(data) < length:
        part = sock.recv(length - len(data))
        if not part:
            raise ConnectionError("connection closed by the ESP32 (other client active or IP not allowed?)")
        data += part
    return data


def get_version(sock):
    data = query(sock, GET_VER, 6)
    if data[:2] != b"{d" or data[5:] != b"}":
        raise ValueError(f"unexpected answer: {data.hex(' ')}")
    return data[2], data[3], data[4]


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("host")
    parser.add_argument("--port", type=int, default=8899)
    parser.add_argument("--count", type=int, default=200, help="number of timed version queries")
    args = parser.parse_args()

    try:
        with socket.create_connection((args.host, args.port), timeout=5) as sock:
            sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            major, minor, module = get_version(sock)
            print(f"Board:    {MODULES.get(module, 'unknown')} (module ID {module}), system firmware {major}.{minor}")
            print("Board IP: " + ".".join(str(b) for b in query(sock, GET_IP, 4)))
            times = []
            for _ in range(args.count):
                start = time.perf_counter()
                if get_version(sock) != (major, minor, module):
                    raise ValueError("answer changed between two queries")
                times.append((time.perf_counter() - start) * 1000)
            if times:
                print(f"Answers:  {len(times)} of {args.count} OK, median {statistics.median(times):.1f} ms, max {max(times):.1f} ms")
    except (OSError, ValueError) as error:
        print(f"FAILED: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
