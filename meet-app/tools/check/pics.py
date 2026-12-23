# Pictures (photos, logos, rings): the pixels inside each picture's box and its ring, website vs app.
# A photo drawn off-centre, oval or over its ring shows up here even when the box itself is in the right place.
import sys
from PIL import Image, ImageChops
import numpy as np
def load(p):
    d={}
    for l in open(p):
        k,*v=l.rsplit(' ',4); d[k]=list(map(float,v))
    return d
wb=load(sys.argv[1]); ab=load(sys.argv[2]); W=Image.open(sys.argv[3]).convert('RGB'); A=Image.open(sys.argv[4]).convert('RGB')
bad=0
for k,b in wb.items():
    last=k.rsplit('/',1)[-1]
    if not (last.startswith('img') or last.startswith('div.ring') or last.startswith('span.av') or last.startswith('div.av')): continue
    if k not in ab or b[2]<=0 or b[0]<0 or (b[1]+b[3])*2>min(W.height,A.height): continue
    x,y,w,h=[round(v*2) for v in b]; pad=4
    c1=np.asarray(W.crop((x-pad,y-pad,x+w+pad,y+h+pad))).astype(int); c2=np.asarray(A.crop((x-pad,y-pad,x+w+pad,y+h+pad))).astype(int)
    off=(np.abs(c1-c2).max(axis=2)>60).mean()
    flag=off>0.06
    bad+=flag
    print('%s %-90s %.1f%% of pixels differ'%('BAD' if flag else 'ok ',k[-90:],off*100))
print('pictures that differ:',bad)
