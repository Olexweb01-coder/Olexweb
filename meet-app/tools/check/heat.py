# where the app's picture differs from the website's: a heat map and the worst areas
import sys
from PIL import Image, ImageChops
import numpy as np
w=Image.open(sys.argv[1]).convert('RGB'); a=Image.open(sys.argv[2]).convert('RGB')
h=min(w.height,a.height); w=w.crop((0,0,w.width,h)); a=a.crop((0,0,a.width,h))
d=np.asarray(ImageChops.difference(w,a)).max(axis=2)
print('mean diff', d.mean().round(2), 'pixels >40:', (d>40).mean().round(4))
B=40
cells=[]
for y in range(0,h,B):
    for x in range(0,w.width,B):
        c=d[y:y+B,x:x+B]; cells.append(((c>40).mean(), x//2, y//2))
cells.sort(reverse=True)
for s,x,y in cells[:15]: print('%.2f at %d,%d (dp)'%(s,x,y))
m=Image.fromarray(np.minimum(d*4,255).astype('uint8')); m.save(sys.argv[3])
