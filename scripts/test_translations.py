import unittest
from check_translations import check, signature

class FormatTests(unittest.TestCase):
    def test_reorder(self):
        self.assertEqual(signature('%1$s %2$d'), signature('%2$d %1$s'))
    def test_percent(self):
        self.assertEqual(signature('%d%% %n'), signature('%1$d'))
    def test_type(self):
        self.assertNotEqual(signature('%1$s'), signature('%1$d'))
    def test_repeated(self):
        self.assertEqual(signature('%s %<s'), signature('%1$s %1$s'))
    def test_empty(self):
        self.assertEqual(check({'k':'a', 'b':'q'}, {'k':' '}), (['b'], ['k']))
    def test_missing_argument(self):
        self.assertNotEqual(signature('%1$s %2$d'), signature('%1$s'))

if __name__ == '__main__':
    unittest.main()
