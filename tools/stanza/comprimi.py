import os, shutil, sys
from PIL import Image
src, dst = sys.argv[1:3]
os.makedirs(dst, exist_ok=True)
for name, q in dict(luce=94, schermo=92, attorno=92, superfici=86, fuori=90, oggetti=90).items():
    Image.open(f'{src}/{name}.png').save(f'{dst}/{name}.webp', quality=q, method=5)
shutil.copy(f'{src}/stanza.bin', dst)
for f in sorted(os.listdir(dst)): print(f, os.path.getsize(f'{dst}/{f}') // 1024, 'KB')
