import unittest
from pathlib import Path
from curated_release_notes import select
ROOT=Path(__file__).resolve().parents[2]
class CuratedNotesTest(unittest.TestCase):
    def test_channel_independent(self):
        text=(ROOT/"RELEASE_NOTES.md").read_text()
        exp,stable=[select(text,c) for c in ("Experimental","Stable")]
        self.assertNotEqual(exp,stable)
        self.assertEqual(exp.splitlines(),[l for l in text.split("## Stable")[0].splitlines() if l.startswith("- ")])
        self.assertEqual(stable.splitlines(),[l for l in text.split("## Stable")[1].splitlines() if l.startswith("- ")])
        workflow=(ROOT/".github/workflows/build.yml").read_text()
        self.assertIn('curated_release_notes.py "$channel"',workflow)
        self.assertNotIn("git log --no-merges --pretty",workflow)
    def test_reject_invalid(self):
        e="## Experimental\n"+"- Changed: Example\n"*3;s="## Stable\n"+"- Added: Other\n"*3
        for invalid in [e,e+s+"## Stable\n",e+s+"- internal commit\n",e+s+"- Added: "+"x"*181,e+s+"- Fixed: bad\x00note"]:
            with self.assertRaises(ValueError):select(invalid,"Experimental")
        self.assertNotEqual(select(e+s,"Experimental"),select(e+s,"Stable"))
if __name__=="__main__":unittest.main()
