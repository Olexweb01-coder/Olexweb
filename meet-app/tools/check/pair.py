import sys
from PIL import Image, ImageDraw, ImageFont
web,app,out=sys.argv[1:4]
a=Image.open(web).convert('RGB'); b=Image.open(app).convert('RGB')
if a.width!=b.width: a=a.resize((b.width, round(a.height*b.width/a.width)))
h=max(a.height,b.height); gap=40; top=70
im=Image.new('RGB',(a.width+b.width+gap,h+top),(255,255,255))
im.paste(a,(0,top)); im.paste(b,(a.width+gap,top))
d=ImageDraw.Draw(im)
try: f=ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf',34)
except: f=None
d.text((20,16),'Website',fill=(0,0,0),font=f); d.text((a.width+gap+20,16),'App',fill=(0,0,0),font=f)
im.save(out)
