import os, shutil, sys
from PIL import Image
src, dst = sys.argv[1:3]
os.makedirs(dst, exist_ok=True)
# la luce senza perdita: compressa lasciava aloni verdi e rosa sui muri
for name, q in dict(luce=100, schermo=100, attorno=94, superfici=88, fuori=92, oggetti=92).items():
    Image.open(f'{src}/{name}.png').save(f'{dst}/{name}.webp', quality=q, method=5, lossless=q == 100)
shutil.copy(f'{src}/stanza.bin', dst)
for f in sorted(os.listdir(dst)): print(f, os.path.getsize(f'{dst}/{f}') // 1024, 'KB')
