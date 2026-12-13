"""Быстрые проверки диагностического инструмента без модели, сети и БД."""
import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location("probe", Path(__file__).with_name("probe-opus-products.py"))
probe = importlib.util.module_from_spec(spec)
spec.loader.exec_module(probe)


class ProbeChecks(unittest.TestCase):
    def test_only_local_read_endpoint(self):
        self.assertEqual("http://127.0.0.1:8080", probe.local_base_url("http://127.0.0.1:8080/"))
        for url in ["https://example.org", "http://user:pass@localhost", "http://localhost/?secret=1", "http://localhost/path"]:
            with self.subTest(url=url), self.assertRaises(ValueError):
                probe.local_base_url(url)

    def test_keeps_numbers_with_russian_decimal_comma(self):
        self.assertEqual([], probe.flags("Milk 3.2%", "Молоко 3,2%"))
        self.assertIn("Изменены или потеряны числа", probe.flags("Milk 2%", "Молоко 0%"))

    def test_flags_english_copy_but_never_claims_semantic_quality(self):
        self.assertIn("Нет русского текста", probe.flags("Milk", "Milk"))
        self.assertEqual([], probe.flags("Oat bran", "Овсяная шелуха"))


if __name__ == "__main__":
    unittest.main()
