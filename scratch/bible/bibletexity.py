from forbantearny.config import resource_path
from lxml import etree
import glob

BIBLES_PATH = 'C:/Users/Admin/Downloads/Bibles/'
'SF_2009-01-20_ENG_ASV_(AMERICAN STANDARD VERSION)/SF_2009-01-20_ENG_ASV_(AMERICAN STANDARD VERSION).xml'

bible_paths = []
for bible_path in glob.glob(BIBLES_PATH + '**/*.xml'):
    print(bible_path)
    bible_paths.append(bible_path)

def get_bible_text(bible_path):
    tree = etree.parse(bible_path)

    text = []

    # bible = soup['XMLBIBLE']
    for book in tree.findall('BIBLEBOOK'):
        for chapter in book.findall('CHAPTER'):
            for verse in chapter.findall('VERS'):
                text.append(verse.text)

    bible_text = ' '.join(text)
    return bible_text

for bible_path in bible_paths:
    bible_text = get_bible_text(bible_path)
    print(bible_text[:45])
    print(len(bible_text))

    name = input(bible_path.split('/')[-1]+": ")
    with open(f'{resource_path("runtime")}/bibles/{name}.txt', 'w', encoding='utf-8') as f:
        f.write(bible_text)