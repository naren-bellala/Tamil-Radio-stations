"""Renders the Radio look's pictures with Blender (pip install bpy). See README.md here.

  python render.py <layout> <pass> <scale> <samples> <out.png>
  pass: off | on | wheel0..wheel5 | room
With `off` and a name ending in .blend it saves the set as a Blender file to edit by hand (blend.py).
"""
import bpy, bmesh, math, os, sys
import numpy as np
from mathutils import Vector
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import layout as G
key, what, scale, spp, out = sys.argv[1], sys.argv[2], float(sys.argv[3]), int(sys.argv[4]), sys.argv[5]
L = G.LAYOUTS[key]; W, H = L['front']; SW, SH = L['stage']; OX, OY = L['origin']
ON = what == 'on'; ROOM = what == 'room'; WHEEL = int(what[5:]) if what.startswith('wheel') else 0
HERE = os.path.dirname(os.path.abspath(__file__))
bpy.ops.wm.read_factory_settings(use_empty=True); sc = bpy.context.scene
U = .02                     # Blender units to a millimetre
def X(x): return (x-W/2)*U
def Z(y): return (H-y)*U
DEPTH=L['depth']*U
# ---------- materials
def mat(name,col=(.8,.8,.8),metal=0,rough=.4,coat=0,emit=None,es=1,aniso=0,sheen=0):
    m=bpy.data.materials.new(name); m.use_nodes=True; b=m.node_tree.nodes['Principled BSDF']
    b.inputs['Base Color'].default_value=(*col,1); b.inputs['Metallic'].default_value=metal; b.inputs['Roughness'].default_value=rough
    b.inputs['Coat Weight'].default_value=coat; b.inputs['Coat Roughness'].default_value=.06; b.inputs['Anisotropic'].default_value=aniso
    if emit: b.inputs['Emission Color'].default_value=(*emit,1); b.inputs['Emission Strength'].default_value=es
    return m
def N(m,t,**k):
    n=m.node_tree.nodes.new(t)
    for a,v in k.items(): setattr(n,a,v)
    return n
def lk(m,a,b): m.node_tree.links.new(a,b)
def P(m): return m.node_tree.nodes['Principled BSDF']
def wood(name,dark,light,axis='Z',sc_=1,coat=.6):
    m=mat(name,rough=.35,coat=coat); tc=N(m,'ShaderNodeTexCoord'); mp=N(m,'ShaderNodeMapping')
    s={'Z':(7,7,.55),'X':(.55,7,7)}[axis]; mp.inputs['Scale'].default_value=[a*sc_ for a in s]
    n1=N(m,'ShaderNodeTexNoise'); n1.inputs['Scale'].default_value=1.3; n1.inputs['Detail'].default_value=9; n1.inputs['Distortion'].default_value=1.1
    n2=N(m,'ShaderNodeTexNoise'); n2.inputs['Scale'].default_value=9; n2.inputs['Detail'].default_value=4
    r=N(m,'ShaderNodeValToRGB'); r.color_ramp.elements[0].position=.32; r.color_ramp.elements[1].position=.68
    r.color_ramp.elements[0].color=(*dark,1); r.color_ramp.elements[1].color=(*light,1)
    mx=N(m,'ShaderNodeMix',data_type='RGBA',blend_type='MULTIPLY'); mx.inputs['Factor'].default_value=.55
    lk(m,tc.outputs['Object'],mp.inputs[0]); out=mp.outputs[0]
    if axis=='Z':
        m2=N(m,'ShaderNodeMapping'); m2.inputs['Scale'].default_value=(.55,7,7); lk(m,tc.outputs['Object'],m2.inputs[0]); g=N(m,'ShaderNodeNewGeometry'); sp=N(m,'ShaderNodeSeparateXYZ'); lk(m,g.outputs['True Normal'],sp.inputs[0])
        ab=N(m,'ShaderNodeMath',operation='ABSOLUTE'); lk(m,sp.outputs[2],ab.inputs[0]); gt=N(m,'ShaderNodeMath',operation='GREATER_THAN'); gt.inputs[1].default_value=.71; lk(m,ab.outputs[0],gt.inputs[0])
        mv=N(m,'ShaderNodeMix',data_type='VECTOR'); lk(m,gt.outputs[0],[q for q in mv.inputs if q.enabled and q.name=='Factor'][0]); out=mv.outputs['Result'] if mv.outputs['Result'].enabled else [q for q in mv.outputs if q.enabled][0]
        [lk(m,o_,[q for q in mv.inputs if q.enabled and q.name==nm_][0]) for o_,nm_ in ((mp.outputs[0],'A'),(m2.outputs[0],'B'))]
    lk(m,out,n1.inputs['Vector']); lk(m,out,n2.inputs['Vector'])
    lk(m,n1.outputs[0],r.inputs[0]); lk(m,r.outputs[0],mx.inputs['A']); r2=N(m,'ShaderNodeValToRGB'); r2.color_ramp.elements[0].color=(.35,.3,.28,1); r2.color_ramp.elements[0].position=.35; r2.color_ramp.elements[1].position=.6
    lk(m,n2.outputs[0],r2.inputs[0]); lk(m,r2.outputs[0],mx.inputs['B']); lk(m,mx.outputs['Result'],P(m).inputs['Base Color'])
    bp=N(m,'ShaderNodeBump'); bp.inputs['Strength'].default_value=.12; bp.inputs['Distance'].default_value=.01; lk(m,n2.outputs[0],bp.inputs['Height']); lk(m,bp.outputs[0],P(m).inputs['Normal'])
    return m
def brushed(name,col,rough=.32,axis='X'):
    m=mat(name,col,1,rough,aniso=.5); tc=N(m,'ShaderNodeTexCoord'); mp=N(m,'ShaderNodeMapping'); mp.inputs['Scale'].default_value=(1.2,160,160)
    n=N(m,'ShaderNodeTexNoise'); n.inputs['Scale'].default_value=1.5; n.inputs['Detail'].default_value=6
    mr=N(m,'ShaderNodeMapRange'); mr.inputs['To Min'].default_value=rough-.1; mr.inputs['To Max'].default_value=rough+.16
    lk(m,tc.outputs['Object'],mp.inputs[0]); lk(m,mp.outputs[0],n.inputs['Vector']); lk(m,n.outputs[0],mr.inputs[0]); lk(m,mr.outputs[0],P(m).inputs['Roughness'])
    bp=N(m,'ShaderNodeBump'); bp.inputs['Strength'].default_value=.08; bp.inputs['Distance'].default_value=.004; lk(m,n.outputs[0],bp.inputs['Height']); lk(m,bp.outputs[0],P(m).inputs['Normal'])
    return m
def textured(name,col,rough,coat,size,depth,mottle=.25):
    "painted or leather surface: fine grain, and colour that wanders a little"
    m=mat(name,col,0,rough,coat); tc=N(m,'ShaderNodeTexCoord'); v=N(m,'ShaderNodeTexVoronoi'); v.inputs['Scale'].default_value=size
    n=N(m,'ShaderNodeTexNoise'); n.inputs['Scale'].default_value=1.7; n.inputs['Detail'].default_value=8; rp=N(m,'ShaderNodeValToRGB'); e=rp.color_ramp.elements
    e[0].position=.3; e[1].position=.7; e[0].color=(*[q*(1-mottle) for q in col],1); e[1].color=(*[min(1,q*(1+mottle*.5)) for q in col],1)
    lk(m,tc.outputs['Object'],v.inputs['Vector']); lk(m,tc.outputs['Object'],n.inputs['Vector']); lk(m,n.outputs[0],rp.inputs[0]); lk(m,rp.outputs[0],P(m).inputs['Base Color'])
    bp=N(m,'ShaderNodeBump'); bp.inputs['Strength'].default_value=depth; bp.inputs['Distance'].default_value=.01; lk(m,v.outputs['Distance'],bp.inputs['Height']); lk(m,bp.outputs[0],P(m).inputs['Normal'])
    return m
def backlit(name,edge=.55):
    "an amber face lit from behind: brightest low in the middle"
    m=mat(name,(0,0,0),0,.12); P(m).inputs['Specular IOR Level'].default_value=.35
    uv=N(m,'ShaderNodeUVMap'); mp=N(m,'ShaderNodeMapping'); mp.inputs['Location'].default_value=(-.5,-.35,0)
    ln=N(m,'ShaderNodeVectorMath',operation='LENGTH'); rp=N(m,'ShaderNodeValToRGB'); e=rp.color_ramp.elements
    e[0].color=(1,.80,.46,1); e[0].position=.05; e[1].color=(.42,.14,.02,1); e[1].position=.86; q=e.new(edge); q.color=(.86,.45,.11,1)
    lk(m,uv.outputs[0],mp.inputs[0]); lk(m,mp.outputs[0],ln.inputs[0]); lk(m,ln.outputs['Value'],rp.inputs[0]); lk(m,rp.outputs[0],P(m).inputs['Emission Color']); P(m).inputs['Emission Strength'].default_value=.95
    return m
# ---------- geometry
def rr(x,y,w,h,r,n=10):
    r=max(.01,min(r,w/2-.01,h/2-.01)); pts=[]
    for cx,cy,a0 in ((x+w-r,y+r,-90),(x+w-r,y+h-r,0),(x+r,y+h-r,90),(x+r,y+r,180)):
        for i in range(n+1):
            a=math.radians(a0+90*i/n); pts.append((cx+r*math.cos(a),cy+r*math.sin(a)))
    return pts
def obj(name,bm,m,bev=0,seg=4,smooth=True,wn=True):
    bmesh.ops.recalc_face_normals(bm,faces=bm.faces); me=bpy.data.meshes.new(name); bm.to_mesh(me); bm.free(); o=bpy.data.objects.new(name,me); sc.collection.objects.link(o); me.materials.append(m)
    if smooth:
        for p in me.polygons: p.use_smooth=True
    if bev:
        b=o.modifiers.new('b','BEVEL'); b.width=bev; b.segments=seg; b.limit_method='ANGLE'; b.angle_limit=math.radians(50); b.harden_normals=False
    if wn: w=o.modifiers.new('w','WEIGHTED_NORMAL'); w.keep_sharp=True
    return o
def slab(rect,f,b,m,r=2,bev=.02):
    "rounded slab from front depth f to back depth b (positive = towards the viewer)"
    bm=bmesh.new(); p=rr(*rect,r); A=[bm.verts.new((X(x),-f*U,Z(y))) for x,y in p]; B=[bm.verts.new((X(x),-b*U,Z(y))) for x,y in p]; n=len(p)
    bm.faces.new(A); bm.faces.new(B[::-1])
    for i in range(n): bm.faces.new((A[i],A[(i+1)%n],B[(i+1)%n],B[i]))
    return obj('slab',bm,m,bev)
def ring(rect,t,f,b,m,r=3,ri=None,bev=.012):
    x,y,w,h=rect; bm=bmesh.new(); po=rr(x-t,y-t,w+2*t,h+2*t,r); pi=rr(x,y,w,h,ri if ri is not None else max(.3,r-t)); n=len(po)
    a=[[bm.verts.new((X(px),-d*U,Z(py))) for px,py in q] for q,d in ((po,f),(pi,f),(pi,b),(po,b))]
    for k in range(4):
        for i in range(n): bm.faces.new((a[k][i],a[k][(i+1)%n],a[(k+1)%4][(i+1)%n],a[(k+1)%4][i]))
    return obj('ring',bm,m,bev)
def decal(rect,f,m,uvrect=None):
    x,y,w,h=rect; bm=bmesh.new(); uv=bm.loops.layers.uv.new(); c=[(x,y),(x+w,y),(x+w,y+h),(x,y+h)]
    fa=bm.faces.new([bm.verts.new((X(a),-f*U,Z(b))) for a,b in c][::-1])
    u=uvrect or (0,0,W,H)
    for l,(a,b) in zip(fa.loops,c[::-1]): l[uv].uv=((a-u[0])/u[2],1-(b-u[1])/u[3])
    me=bpy.data.meshes.new('d'); bm.normal_update(); bm.to_mesh(me); bm.free(); me.materials.append(m); o=bpy.data.objects.new('d',me); sc.collection.objects.link(o); return o
def cyl(p0,p1,r0,r1,m,n=64,bev=0,knurl=0):
    p0,p1=Vector(p0),Vector(p1); d=p1-p0; q=d.to_track_quat('Z','Y'); bm=bmesh.new()
    def loop(c,r): 
        o=[]
        for i in range(n):
            a=2*math.pi*i/n; k=r*(1-knurl*(.5+.5*math.cos(math.pi*i))) if knurl else r
            o.append(bm.verts.new(c+q@Vector((k*math.cos(a),k*math.sin(a),0))))
        return o
    A,B=loop(p0,r0),loop(p1,r1); bm.faces.new(A[::-1]); bm.faces.new(B)
    for l_ in (A,B):
        for i in range(n): bm.edges.get((l_[i],l_[(i+1)%n])).smooth=False
    for i in range(n): bm.faces.new((A[i],A[(i+1)%n],B[(i+1)%n],B[i]))
    return obj('cyl',bm,m,bev,3,not knurl,False)
def C(x,y,f): return (X(x),-f*U,Z(y))
def ball(c,r,m):
    bm=bmesh.new(); bmesh.ops.create_uvsphere(bm,u_segments=48,v_segments=24,radius=r); bmesh.ops.translate(bm,verts=bm.verts,vec=c); return obj('ball',bm,m)
def lin(h):
    return tuple((q/12.92 if q<=.04045 else ((q+.055)/1.055)**2.4) for q in ((h>>16&255)/255,(h>>8&255)/255,(h&255)/255))
sage=textured('sage',(.22,.34,.26),.42,.4,38,.15,.18); cream=textured('cream',(.80,.68,.46),.35,.5,60,.05,.12); leather=textured('leather',(.13,.042,.016),.40,.3,30,.5,.45); thread=mat('thread',(.72,.52,.30),0,.7)
walnut=wood('walnut',(.10,.030,.010),(.36,.135,.048),'X'); table=wood('table',(.045,.018,.009),(.13,.055,.025),'X',.55,.35)
steel=brushed('steel',(.62,.58,.51)); plate=brushed('plate',(.78,.53,.22),.26); chrome=mat('chrome',(.86,.86,.86),1,.09); satin=mat('satin',(.90,.87,.80),1,.33); brass=mat('brass',(.80,.52,.20),1,.24)
mesh=mat('mesh',(.42,.30,.13),1,.42); dark=mat('dark',(.03,.026,.022),0,.45); ink=mat('ink',(.05,.03,.018),0,.6); glass=mat('glass',(.010,.008,.006),0,.3); P(glass).inputs['Specular IOR Level'].default_value=.25
meterface,dialface=backlit('meterface',.5),backlit('dialface',.6)
for m in (meterface,dialface): P(m).inputs['Emission Strength'].default_value=.88
P(dialface).inputs['Specular IOR Level'].default_value=.08; P(dialface).inputs['Roughness'].default_value=.4
# The parts taken from the CAD model (see README.md), by the colours it gave them.
PARTS=np.load(os.path.join(HERE,'parts.npz'))
M={0xa9a8a4:satin,0xc4c2bc:satin,0xb5b4b0:satin,0x8f9296:satin,0x5d5953:mat('knurl',(.11,.10,.09),.6,.38),0xb8964f:brass,0x6e4632:leather}
def part(name,at,s=1,swap=None,flip=False):
    "a CAD part at `at` (x, y on the front; depth), scaled by s; flip turns it upside down"
    v=PARTS[name+'_v']/100*s*U; f=PARTS[name+'_f'].astype(int); c=PARTS[name+'_c']
    if flip: v=v*(1,1,-1); f=f[:,::-1]
    v=v+np.array([X(at[0]),-at[2]*U,Z(at[1])]); me=bpy.data.meshes.new(name); me.from_pydata(v.tolist(),[],f.tolist()); o=bpy.data.objects.new(name,me); sc.collection.objects.link(o); slot={}
    for q in np.unique(c).tolist(): slot[q]=len(me.materials); me.materials.append((swap or {}).get(q) or M.get(q) or mat('c%x'%q,lin(q),0,.4,.3))
    me.polygons.foreach_set('material_index',np.array([slot[q] for q in c.tolist()],dtype=np.int32)); me.polygons.foreach_set('use_smooth',np.ones(len(c),bool)); me.set_sharp_from_angle(angle=math.radians(32)); me.update(); return o
chromes={k:chrome for k in (0xa9a8a4,0xc4c2bc,0xb5b4b0,0x8f9296)}
# ---------- cabinet
R0,R1=L['radius']; F=6
ring((F,F,W-2*F,H-2*F),F,3,-L['depth'],sage,R0,R1,.045); slab((F-1,F-1,W-2*F+2,H-2*F+2),-2.5,-L['depth']+2.5,walnut,R1-1,0)
bm=bmesh.new(); bmesh.ops.create_cube(bm,size=1); bmesh.ops.scale(bm,verts=bm.verts,vec=((W-26)*U,DEPTH-.3,.05)); o=obj('top',bm,walnut,.012); o.location=(0,DEPTH/2+.03,H*U)
for x in (24,W-24):
    for y in (.4,DEPTH-.4): cyl((X(x),y,.02),(X(x),y,-.12),.14,.12,dark,48,.015)
for r,m in [(r,cream) for r in L['creams']]+[(r,sage) for r in L['sages']]: slab(r,0,-2.5,m,4,.01)
for r in L['walnuts']: slab(r,1.5,-2.5,walnut,.3,.004)
# ---------- top row: lamp, name plate, clock, settings
lx,ly=L['lamp']; cyl(C(lx,ly,0),C(lx,ly,1.6),.085,.08,chrome,48,.01)
ball(C(lx,ly,1.4),.056,mat('jewel',(1,.45,.08),0,.12,.6,(1,.42,.06),1.5) if ON else mat('jewel',(.16,.06,.015),0,.12,.6))
slab(L['name'],1.5,0,plate,2.4,.008); x,y,w,h=L['clock']; ring(L['clock'],1.8,2.2,0,steel,3,1.6); slab((x-.5,y-.5,w+1,h+1),.6,0,glass,1.5,0)
gx,gy=L['cog']; cyl(C(gx,gy,0),C(gx,gy,5),.135,.128,dark,72,.008,.06); cyl(C(gx,gy,4.5),C(gx,gy,7),.112,.104,steel,72,.012)
bm=bmesh.new(); pts=[]
for i in range(32):
    a=2*math.pi*(i+.5)/32; r=(.068 if i%4 in (0,1) else .050); pts.append((X(gx)+r*math.cos(a),-.152,Z(gy)+r*math.sin(a)))
bm.faces.new([bm.verts.new(p) for p in pts]); g=bmesh.ops.extrude_face_region(bm,geom=bm.faces[:]); bmesh.ops.translate(bm,verts=[v for v in g['geom'] if isinstance(v,bmesh.types.BMVert)],vec=(0,.03,0)); obj('cog',bm,dark,.003); cyl(C(gx,gy,7.6),C(gx,gy,7.75),.024,.024,steel,32)
# ---------- meters and dial in one brushed frame
slab(L['bezel'],1.1,0,steel,4,.01)
for r,m in [(r,meterface) for r in L['meters']]+[(L['dial'],dialface)]: ring(r,1.6,3.5,0,steel,2.6,1.4,.012); decal(r,G.WINDOW,m,r)
# ---------- now playing: one display, with the logo and the show on it
slab(L['nowp'],G.PLATE,0,steel,3.5,.012)
x,y,w,h=L['display']; ring(L['display'],1.6,3.75,0,dark,3,1.8); slab((x-.5,y-.5,w+1,h+1),2.2,0,glass,2,0)
# ---------- controls
slab(L['ctlp'],G.PLATE,0,steel,3,.012); hh=(G.KEY_DOWN+1 if ON else G.KEY_UP)
for r in [L['play']]+([L['rec']] if L['rec'] else []):
    ring(r,1.8,3.3,1.5,dark,2.6,1.6); slab((r[0]+.6,r[1]+.6,r[2]-1.2,r[3]-1.2),hh,0,steel,1.4,.02)
if L['rec']:
    x,y,w,h=L['rec']; q=(x+w/2,y+h/2); cyl(C(*q,hh-.5),C(*q,hh+.5),.066,.06,mat('rec',(1,.03,.01),0,.15,.8,(1,.05,.02),1.5) if ON else mat('rec',(.50,.014,.007),0,.18,.8),48,.006)
    for r in (L['count'],L['volume']): x,y,w,h=r; ring(r,1.5,3.3,1.5,satin,1.6,.6); slab((x-.5,y-.5,w+1,h+1),2.4,0,glass,.6,0)   # REC TIME, and the volume
# ---------- volume: the CAD model's knob, with a spun cap and its three turned lines; the app draws the pointer and the scale
spun=mat('spun',(.74,.70,.62),1,.27,aniso=.85); tg=N(spun,'ShaderNodeTangent',direction_type='RADIAL',axis='Y'); lk(spun,tg.outputs[0],P(spun).inputs['Tangent'])
k=L['kscale']; knurl=mat('knurlring',(.045,.038,.032),.5,.42); groove=mat('turned',(.07,.06,.05),.6,.4)
o=part('volume',(*L['knob'],0),k,{0xa9a8a4:mat('silver',(.80,.77,.70),1,.24),0x5d5953:knurl}); o.scale.y=G.KNOB_FLAT; o.location.y=-G.PLATE*U
top=G.PLATE+G.KNOB_CAP*k*G.KNOB_FLAT; kx,ky=L['knob']; o=cyl((0,0,0),(0,-.5*U,0),11.5*k*U,11.4*k*U,spun,128,.003); o.location=C(kx,ky,top-.25)   # round its own centre, for the shine
cyl(C(kx,ky,G.PLATE-.2),C(kx,ky,G.PLATE+.25),16*k*U,15.9*k*U,groove,128)   # the shadow line under the base
for r in (2.99,5.45,7.9):
    bpy.ops.mesh.primitive_torus_add(major_radius=r*k*U,minor_radius=.24*k*U,major_segments=128,minor_segments=12,location=C(kx,ky,top+.2),rotation=(math.radians(90),0,0)); o=bpy.context.object; o.data.materials.append(groove); o.data.polygons.foreach_set('use_smooth',np.ones(len(o.data.polygons),bool))
for x,y in L['toggles']: part('toggle',(x,y,0),L['bat'],chromes,flip=not ON)   # up is on
# ---------- speaker: brass wire over the dark
gr=L['grille']; ring(gr,2.6,4,0,brass,4,2,.016); slab((gr[0]-.5,gr[1]-.5,gr[2]+1,gr[3]+1),.2,0,dark,1,0)
for i in range(int(gr[2]/2.24)+1): slab((gr[0]-.4+i*2.24,gr[1]-.4,.85,gr[3]+.8),1.5,.5,mesh,.1,0)
for i in range(int(gr[3]/2.26)+1): slab((gr[0]-.4,gr[1]-.2+i*2.26,gr[2]+.8,.85),1.7,.7,mesh,.1,0)
# ---------- stations: a coloured button each, dim and up when off; lit, and staying down, when picked
for i,(q,k) in enumerate(zip(G.KEY_COLOURS,L['keys'])):
    b,r=k['button'],k['row']; m=brass if ON else steel; c=lin(q); rd=b[2]/2 if b[2]==b[3] else 1.5
    if r: ring((r[0]+1.8,r[1]+1.8,r[2]-3.6,r[3]-3.6),1.8,3.3,0,m,2.8,1.4,.01); slab((r[0]+1,r[1]+1,r[2]-2,r[3]-2),G.LABEL,0,mat('lit%d'%i,(.10,.055,.015),0,.25,.5,(.30,.15,.03),.35) if ON else glass,1.6,0)
    if r: slab((b[0]+b[2],b[1]+b[3]/2-1,r[0]-b[0]-b[2]+.5,2),1.5,0,m,.2,0)
    ring(b,2,2.5,0,m,rd+2,rd+.1,.01)
    slab((b[0]+.3,b[1]+.3,b[2]-.6,b[3]-.6),G.KEY_DOWN if ON else G.KEY_UP,0,mat('key%d'%i,c,0,.16,.9,c,1.7) if ON else mat('key%d'%i,tuple(v*.48 for v in c),0,.2,.7),rd,.022)
# ---------- handle, aerial and side knob
hx,k=L['handle']; o=part('handle',(hx,-1.2,0),k,chromes); o.location.y=DEPTH*.5
R_=(62.9**2+8.2**2)/(2*8.2); half=math.asin(62.9/R_); hz=lambda q:H*U+.025+(q-244)*k*U
for side in (-2.9,2.9):
    for i in range(30):
        p_=[]
        for e_ in (-.30,.30):
            a_=(-.93+1.86*(i+.5+e_)/30)*half; p_.append((X(hx)+(R_+side)*math.sin(a_)*k*U,DEPTH*.5-11.15*k*U,hz(269.5-R_+(R_+side)*math.cos(a_))))
        cyl(*p_,.0065,.0065,thread,10)
# The aerial, asleep: slid shut and folded flat behind the handle, from its hinge on the left to a clip on the right.
a0,a1,k=L['aerial']; at=lambda x,z: (X(x),DEPTH*.8,H*U+.025+z*k*U); rod=8.4
def bar(x0,x1,r,m=chrome,z=rod): cyl(at(x0,z),at(x1,z),r*k*U,r*k*U,m,40,.35*k*U).name='aerial'
cyl(at(a0,-1),at(a0,2),6.4*k*U,6*k*U,chrome,48,.6*k*U).name='aerial'; cyl(at(a0,1.5),at(a0,rod),4*k*U,3.8*k*U,chrome,48,.3*k*U).name='aerial'; ball(at(a0,rod),4.4*k*U,chrome)
bar(a0,a0+11*k,3.5,satin); bar(a0+10*k,a1-17*k,2.7)
for i,r in enumerate((2.2,1.75,1.3)): bar(a1-18*k+i*4.5*k,a1-12.5*k+i*4.5*k,r)   # the ends of the sections inside it
bar(a1-3.6*k,a1,2.3)
cyl(at(a1-30*k,-1),at(a1-30*k,rod-2),2.6*k*U,2.4*k*U,chrome,32,.2*k*U).name='aerial'; bar(a1-33*k,a1-27*k,3.6,satin)   # the clip
# The tuning knob: a drum on the model's side shaft, with ribs deep enough to see it turn.
bm=bmesh.new(); n=G.SIDE_RIBS*8; so=L['sideout']; prof=[(0,.62),(1.2,.62),(1.2,.95),(2.2,1),(so-1.6,1),(so-.5,.93),(so,.86)]; loops=[]
for sx,q in prof:
    lp=[]
    for i in range(n):
        a=2*math.pi*(i/n+WHEEL/G.WHEEL_FRAMES/G.SIDE_RIBS); dip=(0,0,0,0,.7,1,1,.7)[i%8]*2 if q>.9 else 0; r=(L['sider']*q-dip)*U
        lp.append(bm.verts.new((X(W)+sx*U,G.SIDE_BACK*U-r*math.cos(a),Z(L['side'])+r*math.sin(a))))
    loops.append(lp)
for A,B in zip(loops,loops[1:]):
    for i in range(n): bm.faces.new((A[i],A[(i+1)%n],B[(i+1)%n],B[i])).material_index=int(i%8>3)   # dark grooves
bm.faces.new(loops[-1]); drum=obj('drum',bm,mat('drum',(.62,.59,.53),1,.30),0,4,True,False); drum.data.materials.append(mat('groove',(.05,.042,.034),.3,.6)); drum.data.set_sharp_from_angle(angle=math.radians(40))
if what in ('off','on'): drum.visible_camera=False   # the app draws its frames there
# ---------- room
built=list(sc.collection.objects)
wall=mat('wall',(.075,.058,.038),0,.9); bpy.ops.mesh.primitive_plane_add(size=80,location=(0,0,-.12)); floor=bpy.context.object; floor.data.materials.append(table)
bpy.ops.mesh.primitive_plane_add(size=80,location=(0,DEPTH+2.2,0),rotation=(math.radians(90),0,0)); back=bpy.context.object; back.data.materials.append(wall)
# The room picture has the radio's shadow and reflection but not the radio; the others, the reverse.
for o in (built if ROOM else [floor,back]): o.visible_camera=False
def area(loc,tgt,size,power,col=(1,1,1),sy=None):
    l=bpy.data.lights.new('a','AREA'); l.energy=power; l.color=col; l.size=size; l.shape='RECTANGLE'; l.size_y=sy or size; o=bpy.data.objects.new('a',l); o.location=loc; o.rotation_euler=(Vector(tgt)-Vector(loc)).to_track_quat('-Z','Y').to_euler(); sc.collection.objects.link(o)
t=(0,0,H*U/2); hu=H*U; k=L['light']; ex=W*U/2-1.84
area((-5-ex*.5,-6,hu+4.5),t,3.5,560*k,(1,.88,.72)); area((6+ex*.5,-5,hu*.6),t,1.6,130*k,(.8,.88,1),5); area((1.5,DEPTH+.6,hu+4.5),(0,DEPTH*.4,hu),2.5,240,(1,.82,.6)); area((0,-13,hu*.5),t,12,420,(1,.92,.82),9)
wd=bpy.data.worlds.new('w'); sc.world=wd; wd.use_nodes=True; wd.node_tree.nodes['Background'].inputs[0].default_value=(.55,.5,.45,1); wd.node_tree.nodes['Background'].inputs[1].default_value=.35
# ---------- camera: looks straight at the front from above, shifted, so the front stays a true rectangle
cxo,D,up_=[q*U for q in L['cam']]; cam=bpy.data.cameras.new('c'); co=bpy.data.objects.new('c',cam); sc.collection.objects.link(co); sc.camera=co
co.location=(cxo,-D,hu+up_); co.rotation_euler=(math.radians(90),0,0)
fw,fh=(SW*G.ROOM[0],SH*G.ROOM[1]) if ROOM else (SW,SH); big=max(fw,fh)*U; cam.sensor_fit='AUTO'; cam.sensor_width=36; cam.lens=36*D/big
ccx=(SW/2-OX-W/2)*U; ccz=(H-(SH/2-OY))*U; cam.shift_x=(ccx-cxo)/big; cam.shift_y=(ccz-hu-up_)/big; cam.clip_end=200
sc.render.engine='CYCLES'; cy=sc.cycles; cy.samples=spp; cy.use_denoising=True; cy.max_bounces=6; cy.caustics_reflective=False; cy.caustics_refractive=False; cy.sample_clamp_indirect=2
sc.render.resolution_x=round(fw*L['px']*scale); sc.render.resolution_y=round(fh*L['px']*scale); sc.render.film_transparent=not ROOM; sc.view_settings.view_transform='Standard'; sc.view_settings.look='None'; sc.view_settings.exposure=-.1
if what.startswith('wheel'):
    x,y,w,h=[q/L['px'] for q in G.side_box(L)]; x-=2; y-=2; h+=4; sc.render.use_border=True; sc.render.use_crop_to_border=False
    sc.render.border_min_x,sc.render.border_max_x=x/SW,1; sc.render.border_min_y,sc.render.border_max_y=1-(y+h)/SH,1-y/SH
if out.endswith('.blend'):
    import blend; blend.save(bpy,L,U,H,out)
else:
    sc.render.filepath=out; bpy.ops.render.render(write_still=True)
