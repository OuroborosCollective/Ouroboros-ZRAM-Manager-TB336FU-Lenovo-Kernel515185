"""OZM 1.0: offline bugreport reader or strictly read-only ADB assessment."""
import argparse
import gzip
import hashlib
import io
import json
import re
import subprocess
import sys
import tempfile
import zipfile

BUILD = "TB336FU_ROW_OPEN_USER_M1317.3_W_ZUI_17.5.10.271_ST_260616"
PROPS = ("ro.product.model", "ro.build.display.id", "ro.build.version.sdk",
         "ro.build.type", "ro.debuggable", "ro.secure", "init.svc.adbd",
         "ro.boot.flash.locked", "ro.boot.verifiedbootstate", "mmd.enabled_aconfig",
         "persist.sys.zram_wb_enabled", "persist.sys.zram_wb_list",
         "persist.sys.zram_wb_size")
KEYS = ("MemTotal", "MemAvailable", "SwapTotal", "SwapFree")
FILES = ("disksize", "mm_stat", "backing_dev", "bd_stat")
MAX = 2**63 - 1
COMMANDS = {
    "identity": "grep -E '^(Uid|CapEff|Seccomp|NoNewPrivs):' /proc/$$/status; "
                "rc=$?; exit $rc",
    "domain": "id -Z", "mem": "cat /proc/meminfo", "areas": "cat /proc/swaps",
    "psi": "cat /proc/pressure/memory", "pagesize": "getconf PAGESIZE",
    "toggle": "settings get global zram_enabled",
    **{p: "getprop " + p for p in PROPS},
    **{f: "cat /sys/block/zram0/" + f for f in FILES},
}


def uint(src):
    if not re.fullmatch(r"[0-9]{1,19}", src) or int(src) > MAX:
        raise ValueError("number")
    return int(src)


def mem(raw):
    out = {}
    for line in raw.splitlines():
        key, sep, rest = line.partition(":")
        if sep and key in KEYS:
            val, unit = rest.split()
            if key in out or unit != "kB":
                raise ValueError("duplicate or unit")
            out[key] = uint(val)
            if out[key] > MAX // 1024:
                raise ValueError("overflow")
    if (out.keys() != set(KEYS) or out["MemTotal"] == 0
            or out["SwapFree"] > out["SwapTotal"]
            or out["MemAvailable"] > out["MemTotal"]):
        raise ValueError("inconsistent meminfo")
    out["SwapUsed"] = out["SwapTotal"] - out["SwapFree"]
    return out


def identity(src):
    def item(name):
        values = re.findall("^" + name + r":[ \t]+(.+)$", src, re.M)
        if len(values) != 1:
            raise ValueError("missing or duplicate field")
        return values[0].strip()
    uids = [uint(x) for x in item("Uid").split()]
    cap = item("CapEff")
    if len(uids) != 4 or not re.fullmatch("[0-9a-fA-F]{1,16}", cap):
        raise ValueError("identity")
    return {"effectiveUid": uids[1], "sysAdminBit": bool(int(cap, 16) & (1 << 21))}


def areas(src):
    rows = src.splitlines()
    if not rows or rows[0].split() != "Filename Type Size Used Priority".split():
        raise ValueError("swap header")
    out, seen = [], set()
    for row in rows[1:]:
        path, kind, size, used, priority = row.split()
        if path in seen or kind not in ("file", "partition"):
            raise ValueError("area")
        seen.add(path)
        if (uint(used) > uint(size) or uint(size) == 0
                or not re.fullmatch("-?[0-9]{1,6}", priority)):
            raise ValueError("swap fields")
        out.append({"zram": bool(re.fullmatch(r"/dev/(block/)?zram[0-9]+", path)),
                    "kind": kind, "sizeKiB": int(size), "usedKiB": int(used),
                    "priority": int(priority)})
    return out


def parse(name, src):
    if name == "mem":
        return mem(src)
    if name == "identity":
        return identity(src)
    if name == "areas":
        return areas(src)
    if name == "backing_dev":
        if src in ("none", "null", "(none)"):
            return "NONE_REPORTED"
        if not re.fullmatch(r"/dev/[-A-Za-z0-9_./]+", src):
            raise ValueError("backing device")
        return "DEVICE_REPORTED_PATH_REDACTED"
    if name in ("mm_stat", "bd_stat"):
        values = [uint(x) for x in src.split()]
        if not 3 <= len(values) <= 64:
            raise ValueError("stat")
        return values[:3]
    if name in ("disksize", "pagesize"):
        return uint(src)
    if name == "psi":
        result = {}
        for line in src.splitlines():
            parts = line.split()
            if not parts or parts[0] not in ("some", "full") or parts[0] in result:
                raise ValueError("PSI")
            if not parts[-1].startswith("total="):
                raise ValueError("PSI total")
            result[parts[0]] = uint(parts[-1][6:])
        if not result:
            raise ValueError("empty PSI")
        return result
    if name == "toggle" and src in ("null", "UNSET"):
        raise ValueError("unset setting")
    if not re.fullmatch(r"[-a-zA-Z0-9._:]{1,150}", src):
        raise ValueError("unsupported text")
    return src


def field(name, src):
    try:
        value = src.strip()
        if not value:
            return {"status": "EMPTY"}
        if name == "toggle" and value in ("null", "UNSET"):
            return {"status": "NOT_FOUND"}
        return {"status": "OK", "value": parse(name, value)}
    except (ValueError, IndexError):
        return {"status": "INVALID"}


def profile(props):
    return ("KNOWN_BUILD" if props.get("ro.product.model") == "TB336FU"
            and props.get("ro.build.version.sdk") == "36"
            and props.get("ro.build.display.id") == BUILD else "UNVERIFIED_BUILD")


def read_adb(serial, name):
    if name not in COMMANDS:
        raise ValueError("unknown command")
    if not isinstance(serial, str) or not re.fullmatch(
            r"[A-Za-z0-9][A-Za-z0-9.:_-]{0,199}", serial):
        raise ValueError("serial")
    # Temporary files bound memory use even if a broken adb produces a large stream.
    with tempfile.TemporaryFile() as output, tempfile.TemporaryFile() as errors:
        try:
            process = subprocess.Popen(
                ["adb", "-s", serial, "shell", "-T", COMMANDS[name]],
                stdout=output, stderr=errors)
            try:
                returncode = process.wait(timeout=6)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait()
                return {"status": "TIMEOUT"}
        except OSError:
            raise
        output_size = output.seek(0, 2)
        error_size = errors.seek(0, 2)
        if output_size > 65536 or error_size > 65536:
            return {"status": "OVERSIZE"}
        output.seek(0)
        errors.seek(0)
        stdout = output.read(65537)
        stderr = errors.read(65537).lower()
    if returncode or stderr.strip():
        state = "COMMAND_ERROR"
        for text, value in ((b"permission denied", "DENIED"),
                            (b"no such file", "NOT_FOUND"),
                            (b"unauthorized", "UNAUTHORIZED"),
                            (b"offline", "OFFLINE")):
            if text in stderr:
                state = value
        return {"status": state}
    try:
        text = stdout.decode("ascii")
    except UnicodeDecodeError:
        return {"status": "INVALID"}
    return field(name, text)


def adb(serial):
    data = {}
    for key in COMMANDS:
        data[key] = read_adb(serial, key)
        if data[key]["status"] in ("UNAUTHORIZED", "OFFLINE", "TIMEOUT"):
            break
    props = {k: v.get("value") for k, v in data.items()}
    active = (props.get("identity") or {}).get("sysAdminBit")
    return {"schema": 1, "source": "ADB_READ_ONLY", "build": profile(props),
            "swapAction": "NO_SYS_ADMIN" if active is False else "UNVERIFIED",
            "readCount": len(data), "fields": data, "writes": False}


def part(z, item, limit):
    if item.file_size > limit:
        raise ValueError("oversized member")
    with z.open(item) as f:
        data = f.read(limit + 1)
    if len(data) > limit:
        raise ValueError("oversized read")
    return data


def offline(path):
    with open(path, "rb") as f:
        digest = hashlib.file_digest(f, "sha256").hexdigest()
    with zipfile.ZipFile(path) as z:
        def unique(pattern):
            match = [i for i in z.infolist() if re.fullmatch(pattern, i.filename)]
            if len(match) != 1:
                raise ValueError("missing or ambiguous member")
            return match[0]
        memory = mem(part(z, unique("FS/proc/meminfo"), 32768).decode("ascii"))
        buf = part(z, unique(r"FS/proc/config\.gz"), 1024 * 1024)
        with gzip.GzipFile(fileobj=io.BytesIO(buf)) as fp:
            raw = fp.read(2097153)
        if len(raw) > 2097152:
            raise ValueError("config too large")
        cfg = raw.decode("ascii").splitlines()
        item = unique(r"bugreport-[^/]+\.txt")
        if item.file_size > 256 * 1024**2:
            raise ValueError("report too large")
        props, markers, kills = {}, {}, set()
        with z.open(item) as f:
            for n, line in enumerate(f, 1):
                if len(line) > 4096:
                    continue
                if line.startswith(b"["):
                    k, sep, v = line.rstrip().partition(b"]: [")
                    key = k[1:].decode("ascii", "ignore")
                    if sep and key in PROPS and v.endswith(b"]"):
                        if key in props:
                            raise ValueError("ambiguous property")
                        props[key] = parse(key, v[:-1].decode("ascii"))
                        markers[key] = n
                if line.startswith(b"zram_ext "):
                    markers["module"] = n
                if b"at com.android.server.ZramWriteback$" in line:
                    markers["stack"] = n
                if b"lowmemorykiller: Kill " in line and (
                        b"reason: device is not responding" in line):
                    kills.add(line[:18].decode("ascii"))
        return {"schema": 1, "source": "HISTORICAL_REPORT", "sha256": digest,
                "build": profile(props), "memKiB": memory, "properties": props,
                "lines": markers, "kernelFlags": [x for x in cfg if x in (
                    "CONFIG_SWAP=y", "CONFIG_ZRAM=m", "CONFIG_ARM64_4K_PAGES=y",
                    "# CONFIG_ZRAM_WRITEBACK is not set", "CONFIG_ZRAM_WRITEBACK=y")],
                "lmkEventTimes": sorted(kills), "swapAction": "UNVERIFIED",
                "writes": False}


def pressure_percent(before, after, elapsed_micros, same_window):
    """Return full-pressure percentage, or None when the window is not comparable."""
    if not same_window or not isinstance(elapsed_micros, int) or elapsed_micros <= 0:
        return None
    try:
        start = before["full"]
        end = after["full"]
    except (KeyError, TypeError):
        return None
    if end < start:
        return None
    return 100.0 * (end - start) / elapsed_micros


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("mode", choices=("bugreport", "adb"))
    cli.add_argument("input", help="trusted local ZIP or exact adb serial")
    args = cli.parse_args()
    try:
        result = (adb if args.mode == "adb" else offline)(args.input)
    except (OSError, EOFError, ValueError, zipfile.BadZipFile, RuntimeError) as err:
        print(json.dumps({"error": type(err).__name__, "writes": False}))
        return 2
    print(json.dumps(result, indent=2, sort_keys=True))
    if args.mode == "adb" and (len(result["fields"]) != len(COMMANDS)
            or any(v["status"] != "OK" for v in result["fields"].values())):
        return 3
    return 0


if __name__ == "__main__":
    sys.exit(main())
