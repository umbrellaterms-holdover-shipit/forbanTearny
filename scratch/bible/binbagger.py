import os
from lxml import etree
from operator import and_, or_, xor, not_
import numpy as np

BIBLE_PATH = 'C:/Users/Admin/Downloads/Bibles/SF_2009-01-20_ENG_ASV_(AMERICAN STANDARD VERSION)/SF_2009-01-20_ENG_ASV_(AMERICAN STANDARD VERSION).xml'

# with open(BIBLE_PATH) as f:
#     tree = etree.fromstring(f.read())
tree = etree.parse(BIBLE_PATH)

text = []

# bible = soup['XMLBIBLE']
for book in tree.findall('BIBLEBOOK'):
    for chapter in book.findall('CHAPTER'):
        for verse in chapter.findall('VERS'):
            text.append(verse.text)

bible_text = ' '.join(text)
print(bible_text[:45])
print(len(bible_text))

with open('bible.txt', 'w') as f:
    f.write(bible_text)

with open('bible.txt', 'rb') as f:
    bible_bin = f.read()

with open('pi42M.txt', 'rb') as f:
    pi_bin = f.read()


pi_array = np.frombuffer(pi_bin, dtype=np.uint8)
bible_array = np.frombuffer(bible_bin, dtype=np.uint8)

len1, len2 = len(pi_array), len(bible_array)
max_len = max(len1, len2)

if len1 < max_len:
    pi_array = np.pad(pi_array, (0, max_len-len1))
else:
    bible_array = np.pad(bible_array, (0, max_len-len2))

first_mask_array = np.bitwise_xor(pi_array, bible_array)

bits = np.unpackbits(first_mask_array)
bits_string = ''.join(bits[:2048].astype(str))
raw_bytes = bytes(int(bits_string[i:i+8], 2) for i in range(0, len(bits_string)))
text = raw_bytes.decode('utf-8', errors="ignore")
print(text[:100])