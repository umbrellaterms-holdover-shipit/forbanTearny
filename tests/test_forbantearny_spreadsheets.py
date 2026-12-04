import csv
import importlib.util
import tempfile
import unittest
from pathlib import Path

from forbantearny.conversations import (
    Conversation, Message, conversations_to_markdown, conversations_to_workbook,
)
from forbantearny.language.text import heading_outline, markdown_word_count
from forbantearny.spreadsheets import write_csv, write_xlsx, csv_to_xlsx, xlsx_to_csv, xlsx_to_csvs


class TextExportTests(unittest.TestCase):
    def test_markdown_policies(self):
        text = '---\ntitle: metadata\n---\n# A heading\n\nSome words.\n```\nignore these\n```'
        self.assertEqual(markdown_word_count(text), 4)
        self.assertEqual(heading_outline(text), [(1, 'A heading')])
        c = Conversation('1', 'Title', [Message('m', 'user', '```py\nx=1\n```')])
        self.assertEqual(conversations_to_markdown([c]), '# Title\n\n**User:**\n\n```py\nx=1\n```\n\n')

    def test_csv_mapping(self):
        with tempfile.TemporaryDirectory() as root:
            p = Path(root) / 'data.csv'
            write_csv(p, [{'a': 1, 'b': 'comma,inside'}, {'a': 2}])
            with p.open(newline='', encoding='utf-8') as f:
                self.assertEqual(list(csv.reader(f)), [['a', 'b'], ['1', 'comma,inside'], ['2', '']])
            write_csv(p, [])
            self.assertEqual(p.read_bytes(), b'')


@unittest.skipUnless(importlib.util.find_spec('openpyxl'), 'openpyxl not installed')
class WorkbookTests(unittest.TestCase):
    def test_mapping_and_sheet_selection(self):
        with tempfile.TemporaryDirectory() as root:
            root = Path(root)
            p = write_xlsx(root / 'out.xlsx', {'one': iter([{'x': 1, 'y': '=1+1'}, {'x': 2}]), 'two': [{'z': 'abc'}]})
            self.assertEqual(xlsx_to_csv(p, root / 'one.csv', sheet='one').read_text(), 'x,y\n1,=1+1\n2,\n')
            self.assertEqual(xlsx_to_csv(p, root / 'two.csv', sheet=1).read_text(), 'z\nabc\n')
            self.assertEqual([x.name for x in xlsx_to_csvs(p, root / 'all')], ['one.csv', 'two.csv'])
            # Windows must be able to delete a workbook after export.
            p.unlink()

    def test_csv_and_duplicate_conversation_titles(self):
        from openpyxl import load_workbook
        with tempfile.TemporaryDirectory() as root:
            root = Path(root)
            p = root / 'source.csv'
            p.write_text('key,value\na,001\n', encoding='utf-8-sig')
            book = csv_to_xlsx(p, root / 'nested' / 'out.xlsx')
            self.assertEqual(xlsx_to_csv(book, root / 'back.csv').read_text(), 'key,value\na,001\n')
            c = Conversation('1', 'Same', [Message('m', 'user', 'hello')])
            target = root / 'convos.xlsx'
            conversations_to_workbook([c, c], target)
            wb = load_workbook(target, read_only=True)
            try:
                self.assertEqual(wb.sheetnames, ['Same', 'Same1'])
                self.assertEqual(list(wb['Same1'].values), [('Index', 'Role', 'Content'), (0, 'user', 'hello')])
            finally:
                wb.close()
