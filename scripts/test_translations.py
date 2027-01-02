import unittest
import tempfile
from pathlib import Path
from check_translations import check, signature, read, RESOURCE_ROOTS

class FormatTests(unittest.TestCase):
    def test_reorder(self):
        self.assertEqual(signature('%1$s %2$d'), signature('%2$d %1$s'))
    def test_percent(self):
        self.assertEqual(signature('%d%% %n'), signature('%1$d'))
    def test_type(self):
        self.assertNotEqual(signature('%1$s'), signature('%1$d'))
    def test_date_suffix_is_case_sensitive(self):
        self.assertEqual(check({'time': '%1$tM'}, {'time': '%1$tm'}), ([], ['time']))
        self.assertNotEqual(signature('%tY %<ty'), signature('%ty %<ty'))
        self.assertEqual(signature('%tM %<tm'), signature('%TM %<Tm'))
        self.assertEqual(signature('%S'), signature('%s'))
    def test_repeated(self):
        self.assertEqual(signature('%s %<s'), signature('%1$s %1$s'))
    def test_empty(self):
        self.assertEqual(check({'k':'a', 'b':'q'}, {'k':' '}), (['b'], ['k']))
    def test_missing_argument(self):
        self.assertNotEqual(signature('%1$s %2$d'), signature('%1$s'))
    def test_additional_interface_file_is_checked(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root/'strings.xml').write_text('<resources><string name="ready">Ready</string></resources>', encoding='utf-8')
            (root/'checks.xml').write_text('<resources><string name="progress">Loading %1$d</string><string name="retry">Retry</string></resources>', encoding='utf-8')
            self.assertEqual(check(read(root), {'ready':'Ready','progress':'Loading %1$s','retry':''}), ([], ['progress','retry']))
    def test_duplicates_across_files_are_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            root=Path(directory)
            for name in ('strings.xml','checks.xml'):
                (root/name).write_text('<resources><string name="same">Value</string></resources>', encoding='utf-8')
            with self.assertRaisesRegex(ValueError,'duplicate'): read(root)
    def test_both_ui_modules_are_included(self):
        self.assertEqual([root.parents[2].name for root in RESOURCE_ROOTS], ['core','apk'])
        self.assertTrue(all((root/'values').is_dir() for root in RESOURCE_ROOTS))

if __name__ == '__main__':
    unittest.main()
