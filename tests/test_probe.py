"""Pure parser and negative tests. None of these tests call an Android device."""
import sys
import unittest
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
import ozm_probe as p

MEM = "MemTotal: 10 kB\nMemAvailable: 2 kB\nSwapTotal: 8 kB\nSwapFree: 1 kB"
ID = "Uid:\t2000 2000 2000 2000\nCapEff: "
HEADER = "Filename Type Size Used Priority\n"


class Parsing(unittest.TestCase):
    def test_used(self):
        self.assertEqual(p.mem(MEM)["SwapUsed"], 7)

    def test_no_swap(self):
        self.assertEqual(p.mem(MEM.replace("8 kB", "0 kB").replace(
            "1 kB", "0 kB"))["SwapTotal"], 0)

    def test_invalid_memory(self):
        for s in (MEM + "\nSwapFree: 2 kB", MEM.replace("8 kB","0 kB"),
                  MEM.replace("10 kB","0 kB"), "MemTotal: 42 kB",
                  MEM.replace("8 kB","8 MB"), MEM.replace("2 kB","-1 kB"),
                  MEM.replace("8 kB","9223372036854775807 kB")):
            with self.subTest(s=s):
                self.assertEqual(p.field("mem", s)["status"], "INVALID")

    def test_absence(self):
        self.assertFalse(p.identity(ID+"0000000000000000")["sysAdminBit"])

    def test_bit_not_a_grant(self):
        self.assertEqual(p.identity(ID+"00200000"),
                         {"effectiveUid": 2000, "sysAdminBit": True})

    def test_bad_cap(self):
        for x in ("", "-", "20000000000000000", "01\nCapEff: 02"):
            self.assertEqual(p.field("identity", ID+x)["status"], "INVALID")

    def test_empty_areas(self):
        self.assertEqual(p.areas(HEADER), [])

    def test_swap_paths_removed(self):
        out = p.areas(HEADER+"/dev/block/zram0 partition 8 6 300\n"
                      +"/secret/name file 7 3 -2")
        self.assertEqual(len(out), 2)
        self.assertNotIn("secret", str(out))
        self.assertTrue(out[0]["zram"])
        self.assertEqual(out[1]["priority"], -2)

    def test_duplicate_swap(self):
        self.assertEqual(p.field("areas", HEADER+"/x file 7 0 1\n"*2)["status"],
                         "INVALID")

    def test_unknown_stats(self):
        self.assertEqual(p.field("bd_stat", "")["status"], "EMPTY")
        self.assertEqual(p.field("mm_stat", "1 2")["status"], "INVALID")
        self.assertEqual(p.parse("mm_stat", "1 2 3 4"), [1,2,3])

    def test_backing(self):
        self.assertEqual(p.parse("backing_dev", "none"), "NONE_REPORTED")
        self.assertNotIn("/dev", p.parse("backing_dev", "/dev/block/loop42"))

    def test_psi(self):
        self.assertEqual(p.parse("psi", "full avg10=0.1 total=45"), {"full":45})

    def test_wrong_device(self):
        self.assertEqual(p.profile({"ro.product.model":"TB336FU"}),
                         "UNVERIFIED_BUILD")

    def test_serial(self):
        with self.assertRaises(ValueError):
            p.read_adb("x && other", "mem")

    def test_read_only(self):
        for command in p.COMMANDS.values():
            self.assertIn(command.split()[0], {"getprop", "cat", "id", "getconf",
                                                "grep", "settings"})
            self.assertNotRegex(command, r"put |setprop|swapon|swapoff|>| reset|su ")


if __name__ == "__main__":
    unittest.main()
