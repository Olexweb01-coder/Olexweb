# where the letters start inside text boxes, website vs app (in px at 2x)
import sys
from PIL import Image
def load(p):
    d={}
    for l in open(p):
        k,*v=l.rsplit(' ',4); d[k]=list(map(float,v))
    return d
W=Image.open('/tmp/ref/home.png').convert('L'); A=Image.open('/tmp/nshots/home.png').convert('L')
wb=load('/tmp/wboxes/home.boxes'); ab=load('/tmp/nshots/home.boxes')
def ink(im,b):
    x,y,w,h=[round(v*2) for v in b]
    if y+h>im.height or h<=0 or w<=0: return None
    c=im.crop((x,y,x+w,y+h)); px=c.load()
    bg=px[0,0]
    rows=[r for r in range(c.height) if any(abs(px[i,r]-bg)>60 for i in range(c.width))]
    return (rows[0],rows[-1]) if rows else None
for k in sys.argv[1:]:
    for key in wb:
        if key.endswith(k) and key in ab:
            print(k, 'web', ink(W,wb[key]), 'app', ink(A,ab[key]))
