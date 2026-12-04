import random
from lxml import etree as ET
from apps.bibliserve.lib import settings

class BibleVerse:

    def __init__(self, book_element, chapter_element, verse_element):
        self.book = book_element
        self.chapter = chapter_element
        self.verse = verse_element

    @property
    def book_name(self):
        return self.book.get('bname')
    
    @property
    def chapter_number(self):
        return self.chapter.get('cnumber')

    @property
    def verse_number(self):
        return self.verse.get('vnumber')
    
    def __str__(self):
        return self.verse.text

    
    def __repr__(self):
        return f'{self.book_name} {self.chapter_number}:{self.verse_number}'

    


def get_bible_etree():
    return ET.parse(settings.BIBLE_PATH)

def get_random_bible_verse():
    bible_xml = get_bible_etree()
    books = bible_xml.findall('BIBLEBOOK')
    book = random.choice(books)
    chapters = book.findall("CHAPTER")
    chapter = random.choice(chapters)
    verses = chapter.findall("VERS")
    verse = random.choice(verses)
    return BibleVerse(book, chapter, verse)

if __name__ == "__main__":
    print(repr(get_random_bible_verse()))