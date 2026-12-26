"""Original 16x16 arsenal icons. All art is indexed by surface, not item ID."""
from PIL import Image

# Ink, recess, bevel, midtone, light and glint. Dark cores separate the
# cutting edge from the fuller at inventory scale.
PALETTES = {
    'wooden':    '301d0c 56300f 81501f ac7530 d39e50 f3cd82',
    'stone':     '201f20 414042 636263 888789 a9a8a9 d2d1cb',
    'iron':      '19191c 404048 747580 b3b5bb e0e4e4 ffffff',
    'golden':    '452308 91420b cd7910 f5b71a ffe550 fffba1',
    'diamond':   '042e2a 09564c 0d8576 1fc4ae 45f8dc a4fff4',
    'netherite': '170f15 38252d 513b46 705a63 98868b ccbaba',
}
GRIP = '261708 553214 895324 be813d e8b565'
# The three wrap colours belong to the handle, including on wooden weapons.
WRAPS = {
    'wooden': '3d2213 67351b 9d572b',
    'stone': '40251b 753c23 ae6140',
    'iron': '332027 663833 ac6241',
    'golden': '411d26 912532 d74a36',
    'diamond': '232331 3c354a 76516a',
    'netherite': '300f19 611c2a a2383c',
}


def palette(tier):
    return {ch: tuple(bytes.fromhex(col)) for ch,col in zip(
        '#sdmlhopqrvabc', (PALETTES[tier]+' '+GRIP+' '+WRAPS[tier]).split())}


def sprite(name, material):
    color = palette(material)
    pixels = {}

    def rows(top, *lines):
        for y,(x,line) in enumerate(lines,top):
            for i,ch in enumerate(line,x):
                assert 0<=i<16 and 0<=y<16, (name,i,y,line)
                if ch!='.':
                    pixels[i,y]=ch

    def haft(stop, wraps=3, rings=()):
        # Two-tone ash shaft with leather grip and a capped butt.
        for i in range(1,stop+1):
            shade = 'rqp' if i>wraps else ('cba' if i%2 else 'baa')
            if i in rings:
                shade='lms'
            rows(15-i,(i-1,shade))
        rows(14,(1,'md'))

    if name=='knife':
        haft(6,4)
        rows(4,(12,'h'),(10,'hll'),(9,'hlmd'),(8,'hlmd'),(7,'llmd'),
             (4,'l.hlmd'),(4,'mlld'),(5,'sld'),(6,'sdm'),(8,'s'))
    elif name=='knuckles':
        rows(2,(2,'lhmlhmlhmlhm'),(1,'ldlldlldlldlm'),
             (1,'m_#m_#m_#m_#d'),(1,'d##d##d##d##s'),(1,'lmmlmmlmmlmmd'),
             (2,'dslmddddmsds'),(3,'l#______#d'),(3,'d#______#s'),
             (3,'d________s'),(3,'mcbbcbbcad'),(4,'dabbaabs'))
    elif name=='machete':
        haft(6)
        rows(1,(11,'hll'),(9,'hlllm'),(8,'hlmmds'),(7,'llmmds'),
             (7,'lmmdd'),(6,'lmmd'),(6,'lmd'),(5,'hmd'),(4,'lmd'),
             (3,'dsld'),(5,'smd'))
    elif name=='club':
        haft(7)
        rows(1,(10,'lh'),(9,'hlmd'),(8,'hlmmd'),(7,'ldddmd'),
             (6,'hlrdldd'),(6,'lrdmqd'),(6,'mlqpd'),(6,'dldd'),(5,'cld'),(5,'a'))
    elif name=='mace':
        haft(10,3,(5,))
        rows(1,(10,'hl'),(9,'hllmd'),(8,'hlshld'),(7,'hlshlsmd'),
             (7,'mshlsmd'),(7,'dhlssmd'),(8,'mdmdd'),(8,'sld'),(8,'ds'))
    elif name=='hammer':
        haft(9,4,(5,))
        rows(1,(6,'hl'),(5,'hllm'),(4,'hlmdm'),(3,'llmdmm.h'),
             (4,'mddldlm'),(6,'dldsdml'),(7,'mdlmdllm'),(8,'mdsdllm'),
             (9,'lddlmd'),(10,'ddmd'),(11,'ld'))
    elif name=='long_club':
        haft(13,3,(4,9))
        rows(1,(12,'hl'),(11,'hlmd'),(10,'drqmd'),(10,'lmqd'),(9,'hsld'),
             (9,'ldd'),(8,'ds'),(6,'vrp'),(5,'rqp'),(4,'lp'))
    elif name=='longsword':
        haft(6,4,(1,))
        rows(1,(14,'h'),(13,'hl'),(12,'hlm'),(11,'hld'),(10,'lmd'),
             (9,'hmd'),(8,'hld'),(7,'lmd'),(2,'hl..hmd'),(2,'sll.lmd'),
             (4,'ldbds'),(5,'sld'),(6,'smlm'),(8,'ds'))
    elif name=='long_axe':
        haft(12,3,(4,9))
        rows(1,(7,'hlll..l'),(6,'hlmmdlm'),(5,'hlmmmdds'),(5,'lmmdsdmld'),
             (4,'hlmd..dlm'),(4,'lmd...d'),(4,'hm'),(4,'l'))
    elif name=='greataxe':
        haft(11,4,(5,))
        rows(1,(5,'hll....hl'),(4,'hllmm..ld'),(3,'hlmmddldd.l'),(3,'lmd..lmldlm'),
             (3,'ld...smddmml'),(3,'m...lms..sml'),(7,'ds....dm'),(13,'ml'),
             (12,'dml'),(11,'lml'),(10,'llm'),(10,'md'))
    elif name=='great_mace':
        haft(9,4,(5,))
        rows(1,(6,'h......h'),(6,'ld..h.lm'),(7,'dlmdldm'),(5,'hlmlmmds'),
             (7,'lmdhlmml'),(6,'mdmdsdds'),(5,'hlmdmdld'),(7,'dsld.hl'),
             (6,'hl..d..d'),(7,'d'))
    else:
        raise KeyError(name)

    # Leave the spaces in the finger guard open. Ink follows the material at
    # the boundary rather than outlining every separate colour patch.
    for (x,y),ch in tuple(pixels.items()):
        if ch=='_':
            continue
        for a,b in ((x-1,y),(x+1,y),(x,y-1),(x,y+1)):
            if 0<=a<16 and 0<=b<16:
                pixels.setdefault((a,b),'o' if ch in 'opqrvabc' else '#')
    image=Image.new('RGBA',(16,16))
    for xy,ch in pixels.items():
        if ch!='_':
            image.putpixel(xy,(*color[ch],255))
    return image
