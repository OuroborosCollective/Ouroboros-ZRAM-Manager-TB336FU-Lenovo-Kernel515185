"""Compare two local originals against the included minimized historical readings."""
import json
import sys
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "tools"))
from ozm_probe import offline


def main(paths):
    if len(paths) != 2:
        raise SystemExit("Pass both original ZIPs, in order A B")
    events = set()
    for i, original in enumerate(paths, 1):
        expected = json.loads((ROOT / "evidence" / f"report-{i}.json").read_bytes())
        actual = offline(original)
        if actual != expected:
            raise SystemExit(f"report {i}: mismatch, verify source and revision")
        if (actual["build"] != "KNOWN_BUILD" or actual["writes"] is not False
                or actual["memKiB"]["SwapTotal"] != 2872992):
            raise SystemExit("unexpected profile")
        events.update(actual["lmkEventTimes"])
        print(f"report {i}: content and source SHA-256 match")
    if len(events) != 3:
        raise SystemExit("overlap mismatch")
    print("3 distinct LMKD timestamps across overlapping reports")
    print("No ADB, Shizuku or kernel change tested.")


if __name__ == "__main__":
    main(sys.argv[1:])
