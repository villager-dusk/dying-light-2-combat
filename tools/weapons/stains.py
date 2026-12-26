"""Transparent overlay for the original 64x64 skin UV. Both arm sizes share this atlas."""
from PIL import Image
from random import Random
from generate import ASSETS
rng=Random(213)
path=ASSETS/'textures/effect'
path.mkdir(exist_ok=True,parents=True)
mask=Image.new('RGBA',(64,64))
for u,v in ((40,16),(32,48)):
    for x in range(16):
        for y in range(16):
            if rng.random() < (.26 if y<4 else .05+.48*((y-4)/11)**2):
                mask.putpixel((u+x,v+y),(rng.randrange(75,164),4,10,rng.randrange(165,255)))
    for i in range(6):
        x=rng.randrange(15)
        for y in range(rng.randrange(7,14),16):
            mask.putpixel((u+x,v+y),(119,3,10,230))
mask.save(path/'arms.png')
Image.new('RGBA',(2,2),(255,255,255,255)).save(path/'ink.png')

# UV islands on the existing ZombieModel. Leave most of the original face and shirt exposed.
skin=Image.new('RGBA',(64,64))
for u,v,w,h,d in [(0,0,8,8,8),(16,16,8,12,4),(40,16,4,12,4),(32,48,4,12,4)]:
    for x in range(2*(w+d)):
        fall=rng.randrange(1,h+1)
        for y in range(d+h):
            top=y<d
            if top and (x<d or x>=d+2*w):continue
            mark=(top and u!=0) or (u==0 and top and x>=d+w)
            if not mark and (top or y-d>=fall or rng.random()>.47):continue
            tone=rng.choice([(74,1,7),(100,0,6),(140,6,12),(164,12,20)])
            skin.putpixel((u+x,v+y),(*tone,236))
skin.save(path/'wounds.png')
