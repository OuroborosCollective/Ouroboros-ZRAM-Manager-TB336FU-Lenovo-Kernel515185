"""Additional offline and boundary tests. These never contact an Android device."""
import gzip
import io
import json
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
import ozm_probe as p


MEM = ("MemTotal: 3880664 kB\nMemAvailable: 1111492 kB\n"
       "SwapTotal: 2872992 kB\nSwapFree: 1436916 kB\n")


def make_report(path, duplicate_memory=False, oversized_memory=False):
    config = gzip.compress(b"CONFIG_SWAP=y\nCONFIG_ZRAM=m\n# CONFIG_ZRAM_WRITEBACK is not set\n")
    report = (
        b"[ro.product.model]: [TB336FU]\n"
        b"[ro.build.version.sdk]: [36]\n"
        b"[ro.build.display.id]: [TB336FU_ROW_OPEN_USER_M1317.3_W_ZUI_17.5.10.271_ST_260616]\n"
        b"zram_ext test marker\n"
        b"12-31 15:02:59.715 lowmemorykiller: Kill test reason: device is not responding\n"
    )
    memory = MEM.encode("ascii") if not oversized_memory else b"X" * 40000
    with zipfile.ZipFile(path, "w") as archive:
        archive.writestr("FS/proc/meminfo", memory)
        if duplicate_memory:
            archive.writestr("FS/proc/meminfo", MEM.encode("ascii"))
        archive.writestr("FS/proc/config.gz", config)
        archive.writestr("bugreport-test.txt", report)


class ExtendedParsing(unittest.TestCase):
    def test_pressure_window_is_not_guessed(self):
        before = p.parse("psi", "full avg10=0 total=100")
        after = p.parse("psi", "full avg10=0 total=100100")
        self.assertEqual(p.pressure_percent(before, after, 1_000_000, True), 10.0)
        self.assertIsNone(p.pressure_percent(before, after, 1_000_000, False))
        self.assertIsNone(p.pressure_percent(after, before, 1_000_000, True))
        self.assertIsNone(p.pressure_percent(before, after, 0, True))

    def test_error_status_has_no_replacement_value(self):
        for raw in ("", "not a number", "MemTotal: 1 MB"):
            result = p.field("mem", raw)
            self.assertNotEqual(result["status"], "OK")
            self.assertNotIn("value", result)

    def test_unset_setting_has_no_replacement_value(self):
        for raw in ("null", "UNSET"):
            self.assertEqual(p.field("toggle", raw), {"status": "NOT_FOUND"})

    def test_swap_paths_are_not_retained(self):
        result = p.areas("Filename Type Size Used Priority\n"
                         "/dev/block/zram0 partition 8 6 300\n"
                         "/home/private/file file 7 3 -2\n")
        self.assertEqual(len(result), 2)
        self.assertNotIn("private", json.dumps(result))
        self.assertTrue(result[0]["zram"])

    def test_unknown_command_and_serial_are_rejected(self):
        with self.assertRaises(ValueError):
            p.read_adb("device", "not_a_command")
        with self.assertRaises(ValueError):
            p.read_adb("device;id", "mem")

    def test_adb_output_is_bounded(self):
        class Process:
            def __init__(self, command, stdout, stderr):
                self.command = command
                stdout.write(b"x" * 65537)
            def wait(self, timeout=None):
                return 0
            def kill(self):
                pass
        with patch.object(p.subprocess, "Popen", Process):
            self.assertEqual(p.read_adb("device", "mem"), {"status": "OVERSIZE"})

    def test_adb_non_ascii_output_is_invalid_not_replaced(self):
        class Process:
            def __init__(self, command, stdout, stderr):
                stdout.write(b"\\xff")
            def wait(self, timeout=None):
                return 0
            def kill(self):
                pass
        with patch.object(p.subprocess, "Popen", Process):
            self.assertEqual(p.read_adb("device", "toggle"), {"status": "INVALID"})

    def test_offline_extracts_minimal_evidence(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "report.zip"
            make_report(path)
            result = p.offline(str(path))
        self.assertEqual(result["build"], "KNOWN_BUILD")
        self.assertEqual(result["memKiB"]["SwapUsed"], 1436076)
        self.assertEqual(result["lmkEventTimes"], ["12-31 15:02:59.715"])
        self.assertFalse(result["writes"])
        self.assertNotIn("/home/", json.dumps(result))

    def test_offline_rejects_duplicate_members(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "duplicate.zip"
            make_report(path, duplicate_memory=True)
            with self.assertRaises(ValueError):
                p.offline(str(path))

    def test_offline_rejects_oversized_members(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "oversize.zip"
            make_report(path, oversized_memory=True)
            with self.assertRaises(ValueError):
                p.offline(str(path))


if __name__ == "__main__":
    unittest.main()
