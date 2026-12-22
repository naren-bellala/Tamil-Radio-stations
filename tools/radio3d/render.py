"""Renders the Radio look's pictures with Blender (pip install bpy). See README.md here.

  python render.py <layout> <pass> <scale> <samples> <out.png>
  pass: off | on | wheel0..wheel4 | room
"""
import bpy, bmesh, math, os, sys
from mathutils import Vector
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import layout as G
key, what, scale, spp, out = sys.argv[1], sys.argv[2], float(sys.argv[3]), int(sys.argv[4]), sys.argv[5]
L = G.LAYOUTS[key]; W, H = L['front']; SW, SH = L['stage']; OX, OY = L['origin']
ON = what == 'on'; ROOM = what == 'room'; WHEEL = int(what[5:]) if what.startswith('wheel') else 0
HERE = os.path.dirname(os.path.abspath(__file__))
bpy.ops.wm.read_factory_settings(use_empty=True); sc = bpy.context.scene
U = .01
def X(x): return (x-W/2)*U
def Z(y): return (H-y)*U
DEPTH=L['depth']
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
def image(name,path,emit=0,alpha=False,rough=.4,coat=0):
    m=mat(name,(0,0,0),0,rough,coat); t=N(m,'ShaderNodeTexImage'); t.image=bpy.data.images.load(path)
    if emit: lk(m,t.outputs[0],P(m).inputs['Emission Color']); P(m).inputs['Emission Strength'].default_value=emit
    else: lk(m,t.outputs[0],P(m).inputs['Base Color'])
    if alpha: lk(m,t.outputs[1],P(m).inputs['Alpha'])
    return m
walnut=wood('walnut',(.10,.030,.010),(.36,.135,.048)); table=wood('table',(.045,.018,.009),(.13,.055,.025),'X',.55,.35)
def textured(name,col,rough,coat,size,depth,mottle=.25):
    "painted or leather surface: fine grain, and colour that wanders a little"
    m=mat(name,col,0,rough,coat); tc=N(m,'ShaderNodeTexCoord'); v=N(m,'ShaderNodeTexVoronoi'); v.inputs['Scale'].default_value=size
    n=N(m,'ShaderNodeTexNoise'); n.inputs['Scale'].default_value=1.7; n.inputs['Detail'].default_value=8; rp=N(m,'ShaderNodeValToRGB'); e=rp.color_ramp.elements
    e[0].position=.3; e[1].position=.7; e[0].color=(*[q*(1-mottle) for q in col],1); e[1].color=(*[min(1,q*(1+mottle*.5)) for q in col],1)
    lk(m,tc.outputs['Object'],v.inputs['Vector']); lk(m,tc.outputs['Object'],n.inputs['Vector']); lk(m,n.outputs[0],rp.inputs[0]); lk(m,rp.outputs[0],P(m).inputs['Base Color'])
    bp=N(m,'ShaderNodeBump'); bp.inputs['Strength'].default_value=depth; bp.inputs['Distance'].default_value=.01; lk(m,v.outputs['Distance'],bp.inputs['Height']); lk(m,bp.outputs[0],P(m).inputs['Normal'])
    return m
sage=textured('sage',(.21,.33,.25),.45,.35,38,.18,.2); leather=textured('leather',(.115,.036,.014),.42,.25,30,.55,.45); thread=mat('thread',(.62,.42,.22),0,.7)
cream=textured('cream',(.88,.77,.56),.34,.5,60,.05,.12)
steel=brushed('steel',(.60,.56,.49)); brass=brushed('brass',(.78,.55,.24),.28); chrome=mat('chrome',(.86,.86,.86),1,.09); gold=mat('gold',(.80,.55,.22),1,.2)
dark=mat('dark',(.02,.017,.014),0,.45); rubber=mat('rubber',(.03,.028,.026),0,.5,.2)
def backlit(name,edge=.55):
    "an amber face lit from behind: brightest low in the middle"
    m=mat(name,(0,0,0),0,.12); P(m).inputs['Specular IOR Level'].default_value=.35
    uv=N(m,'ShaderNodeUVMap'); mp=N(m,'ShaderNodeMapping'); mp.inputs['Location'].default_value=(-.5,-.35,0)
    ln=N(m,'ShaderNodeVectorMath',operation='LENGTH'); rp=N(m,'ShaderNodeValToRGB'); e=rp.color_ramp.elements
    e[0].color=(1,.80,.46,1); e[0].position=.05; e[1].color=(.42,.14,.02,1); e[1].position=.86; q=e.new(edge); q.color=(.86,.45,.11,1)
    lk(m,uv.outputs[0],mp.inputs[0]); lk(m,mp.outputs[0],ln.inputs[0]); lk(m,ln.outputs['Value'],rp.inputs[0]); lk(m,rp.outputs[0],P(m).inputs['Emission Color']); P(m).inputs['Emission Strength'].default_value=.95
    return m
meterface=backlit('meterface',.5); dialface=backlit('dialface',.6); P(dialface).inputs['Specular IOR Level'].default_value=.08; P(dialface).inputs['Roughness'].default_value=.4; screenm=mat('screen',(.008,.006,.004),0,.14); P(screenm).inputs['Specular IOR Level'].default_value=.35
# ---------- geometry
def rr(x,y,w,h,r,n=10):
    r=min(r,w/2-.01,h/2-.01); pts=[]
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
def slab(rect,f,b,m,r=6,bev=.02):
    "rounded slab from front depth f to back depth b (positive = towards the viewer)"
    bm=bmesh.new(); p=rr(*rect,r); A=[bm.verts.new((X(x),-f,Z(y))) for x,y in p]; B=[bm.verts.new((X(x),-b,Z(y))) for x,y in p]; n=len(p)
    bm.faces.new(A); bm.faces.new(B[::-1])
    for i in range(n): bm.faces.new((A[i],A[(i+1)%n],B[(i+1)%n],B[i]))
    return obj('slab',bm,m,bev)
def ring(rect,t,f,b,m,r=8,ri=None,bev=.012):
    x,y,w,h=rect; bm=bmesh.new(); po=rr(x-t,y-t,w+2*t,h+2*t,r); pi=rr(x,y,w,h,ri if ri is not None else max(1,r-t)); n=len(po)
    a=[[bm.verts.new((X(px),-d,Z(py))) for px,py in q] for q,d in ((po,f),(pi,f),(pi,b),(po,b))]
    for k in range(4):
        for i in range(n): bm.faces.new((a[k][i],a[k][(i+1)%n],a[(k+1)%4][(i+1)%n],a[(k+1)%4][i]))
    return obj('ring',bm,m,bev)
def decal(rect,f,m,uvrect=None):
    x,y,w,h=rect; bm=bmesh.new(); uv=bm.loops.layers.uv.new(); c=[(x,y),(x+w,y),(x+w,y+h),(x,y+h)]
    fa=bm.faces.new([bm.verts.new((X(a),-f,Z(b))) for a,b in c][::-1])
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
def C(x,y,f): return (X(x),-f,Z(y))
def ball(c,r,m):
    bm=bmesh.new(); bmesh.ops.create_uvsphere(bm,u_segments=48,v_segments=24,radius=r); bmesh.ops.translate(bm,verts=bm.verts,vec=c); return obj('ball',bm,m)
def window(rect,f,m_ring,t=4,r=6,sink=.05,proud=.05,li=None):
    ring(rect,t,f+proud,f-.02,m_ring,r+t,r); 
    decal(rect,f+proud-sink,li or screenm,rect)
# ---------- cabinet
FR=L['frame']
ring((FR,FR,W-2*FR,H-2*FR),FR,.16,-DEPTH,sage,L['radius'],L['radius']-FR+2,.045)
inset=L['radius']*.9; TOP=.02
bm=bmesh.new(); bmesh.ops.create_cube(bm,size=1); bmesh.ops.scale(bm,verts=bm.verts,vec=((W-2*inset)*U,DEPTH-.34,TOP*2)); o=obj('top',bm,walnut,.015); o.location=(0,DEPTH/2+.06,H*U)
slab((FR-2,FR-2,W-2*FR+4,H-2*FR+4),0,-DEPTH+.05,walnut,20,0)
ring((FR,FR,W-2*FR,H-2*FR),2.2,.175,.0,gold,L['radius']-FR+4,L['radius']-FR+2,.01)
for x in (W*.14,W*.86):
    for yb in (.35,DEPTH-.35): cyl((X(x),yb,.03),(X(x),yb,-.13),.17,.14,rubber,48,.02)
# ---------- name plate
P1=G.PLATE; slab(L['plate'],P1,0,brass,5,.018)
lx,ly=L['lamp']; cyl(C(lx,ly,P1),C(lx,ly,P1+.045),.085,.08,chrome,48,.01); jewel=mat('jewel',(1,.25,.03),0,.12,.6,(1,.22,.02),1.3) if ON else mat('jewel',(.16,.05,.015),0,.12,.6); ball(C(lx,ly,P1+.04),.058,jewel)
window(L['clock'],P1,chrome,3,4)
gx,gy,gr=L['cog']; cyl(C(gx,gy,P1),C(gx,gy,P1+.10),gr*U,gr*U*.96,dark,72,.01,.05); cyl(C(gx,gy,P1+.09),C(gx,gy,P1+.135),gr*U*.86,gr*U*.80,steel,72,.012)
bm=bmesh.new(); pts=[]
for i in range(8*4):
    a=2*math.pi*(i+.5)/32; r=(7.2 if i%4 in (0,1) else 5.3)*U*gr/14; pts.append((X(gx)+r*math.cos(a),-(P1+.15),Z(gy)+r*math.sin(a)))
bm.faces.new([bm.verts.new(p) for p in pts][::-1]); g=bmesh.ops.extrude_face_region(bm,geom=bm.faces[:]); bmesh.ops.translate(bm,verts=[v for v in g['geom'] if isinstance(v,bmesh.types.BMVert)],vec=(0,.03,0)); obj('cog',bm,dark,.004)
cyl(C(gx,gy,P1+.15),C(gx,gy,P1+.153),2.4*U*gr/14,2.4*U*gr/14,steel,32)
# ---------- dial and meters
P2=G.METAL; slab(L['dialp'],P2,0,cream,8,.02)
for i,r in enumerate(L['meters']):
    window(r,P2,dark,3,5,.045,.05,meterface)
window(L['dial'],P2,gold,3,5,.05,.06,dialface);
# ---------- now playing
slab(L['nowp'],P2,0,steel,8,.02)
x,y,w,h=L['logo']; ring(L['logo'],5.5,P2+.10,P2-.02,gold,21,14,.03); slab((x+1,y+1,w-2,h-2),P2+.085,P2,dark,13,.03)
window(L['screen'],P2,chrome,4,6,.055,.06)
# ---------- controls
slab(L['ctlp'],P2,0,steel,8,.02)
def key3d(rect,f,m,h=.16,r=6):
    ring(rect,3,f+.03,f-.01,dark,r+3,r); x,y,w,hh=rect; slab((x+1.5,y+1.5,w-3,hh-3),f+h,f,m,r-1,.035)
pressed=(G.BUTTON_DOWN if ON else G.BUTTON_UP)-P2
key3d(L['play'],P2,cream,pressed)
if L['rec']:
    key3d(L['rec'],P2,cream,pressed); x,y,w,h=L['rec']
    rm=mat('rec',(1,.03,.01),0,.15,.8,(1,.05,.02),1.5) if ON else mat('rec',(.42,.012,.006),0,.18,.8)
    cyl(C(x+w/2,y+h/2,P2+pressed-.005),C(x+w/2,y+h/2,P2+pressed+.02),.095,.085,rm,48,.01)
x,y,w,h=L['wheel']; ring(L['wheel'],4,P2+.05,P2-.05,chrome,9,5); decal(L['wheel'],P2+.004,dark)
wu=w*U; Rw=(wu*wu/4+.0144)/.24; cz=(-P2-.13+Rw)  # axis vertical, behind the panel
bm=bmesh.new(); n=round(2*math.pi*Rw/G.RIB)*4; hh=(h-3)*U/2; zc=Z(y+h/2); a_,b_=[],[]
for i in range(n):
    a=2*math.pi*i/n+G.RIB*WHEEL/G.WHEEL_FRAMES/Rw; r=Rw-(0 if i%4<2 else .022); a_.append(bm.verts.new((X(x+w/2)+r*math.sin(a),cz-r*math.cos(a),zc+hh))); b_.append(bm.verts.new((X(x+w/2)+r*math.sin(a),cz-r*math.cos(a),zc-hh)))
bm.faces.new(a_); bm.faces.new(b_)
for i in range(n): bm.faces.new((a_[i],a_[(i+1)%n],b_[(i+1)%n],b_[i]))
# keep only the part inside the window
bmesh.ops.bisect_plane(bm,geom=bm.verts[:]+bm.edges[:]+bm.faces[:],plane_co=(X(x+1),0,0),plane_no=(-1,0,0),clear_outer=True)
bmesh.ops.bisect_plane(bm,geom=bm.verts[:]+bm.edges[:]+bm.faces[:],plane_co=(X(x+w-1),0,0),plane_no=(1,0,0),clear_outer=True)
bmesh.ops.bisect_plane(bm,geom=bm.verts[:]+bm.edges[:]+bm.faces[:],plane_co=(0,.0,0),plane_no=(0,1,0),clear_outer=True)
wm=mat('wheelm',(.05,.047,.043),.0,.28,.5); obj('wheel',bm,wm,.006,2,False)
tri=(x+w/2,y-5.5); bm=bmesh.new(); bm.faces.new([bm.verts.new(C(*p,P2+.004)) for p in ((tri[0]-3.5,tri[1]-3),(tri[0]+3.5,tri[1]-3),(tri[0],tri[1]+1.5))]); obj('tri',bm,mat('pointer',(.7,.03,.01),0,.3))
# ---------- volume and speaker
P3=G.CREAM; slab(L['volp'],P3,0,cream,10,.025)
kx,ky,kr=L['knob']; k=kr*U
cyl(C(kx,ky,P3),C(kx,ky,P3+.05),k*1.0,k*.99,chrome,96,.012); cyl(C(kx,ky,P3+.05),C(kx,ky,P3+.20),k*.93,k*.86,dark,120,.0,.06)
spun=mat('spun',(.72,.67,.58),1,.27,aniso=.85); tg=N(spun,'ShaderNodeTangent',direction_type='RADIAL',axis='Y'); lk(spun,tg.outputs[0],P(spun).inputs['Tangent'])
o=cyl((0,0,0),(0,-.06,0),k*.80,k*.74,spun,128,.02); o.location=C(kx,ky,G.KNOB_CAP-.06)
x,y,w,h=L['grille']; ring(L['grille'],4,P3+.05,P3-.05,gold,11,7)
cl=image('cloth',HERE+'/cloth.jpg',0,rough=.95); o=decal(L['grille'],P3+.003,cl,(x,y,118,110))
t=[q for q in cl.node_tree.nodes if q.type=='TEX_IMAGE'][0]; bp=N(cl,'ShaderNodeBump'); bp.inputs['Strength'].default_value=.7; bp.inputs['Distance'].default_value=.02; lk(cl,t.outputs[0],bp.inputs['Height']); lk(cl,bp.outputs[0],P(cl).inputs['Normal'])
ns=L['slats']
for i in range(ns): yy=y+h*(i+1)/(ns+1); slab((x-1,yy-1.6,w+2,3.2),P3+.075,P3+.02,gold,1.5,.008)
# ---------- switches
slab(L['swp'],P3,0,cream,10,.025); x,y,w,h=L['swp']
for i,(sx,sy) in enumerate(G.switches(L)):
    z=L.get('bat',1)
    cyl(C(sx,sy,P3),C(sx,sy,P3+.05*z),.135*z,.13*z,chrome,6,.008); cyl(C(sx,sy,P3+.05*z),C(sx,sy,P3+.10*z),.095*z,.085*z,chrome,48,.01)
    dy=(-17 if ON else 5)*z; tip=C(sx,sy+dy,P3+(.17 if ON else .24)*z); cyl(C(sx,sy,P3+.08*z),tip,.03*z,.05*z,chrome,40); ball(tip,.052*z,chrome)
    lm=mat('l%d'%i,(1,.5,.1) if ON else (.12,.05,.02),0,.2,.5,(1,.45,.08) if ON else None,1.6); ball(C(sx+13*z,y+9,P3+.005),.026*z,lm)
# ---------- station keys
for i,(c,rect) in enumerate(zip(G.KEY_LAMPS,L['keys'])):
    x,y,w,h=rect; ring(rect,2.6,.07,-.01,gold if ON else chrome,9,7); hh=G.KEY_DOWN if ON else G.KEY_UP
    slab((x+1.2,y+1.2,w-2.4,h-2.4),hh,0,dark,6.5,.035)
    lm=mat('k%d'%i,c if ON else tuple(q*.25 for q in c),0,.2,.5,c if ON else tuple(q*.3 for q in c),1.6 if ON else .15); slab((x+w*.2,y+h-(10 if h<90 else 14),w*.6,5 if h<90 else 8),hh+.02,hh-.01,lm,2.4,.008)
# ---------- aerial: telescopic, from the top's rear corner
fx,fa,ln=L['aerial']; ax=X(W*fx); ay=DEPTH*.62; az=H*U
cyl((ax,ay,az-.02),(ax,ay,az+.05),.17,.16,chrome,64,.012); cyl((ax,ay,az+.05),(ax,ay,az+.17),.075,.07,chrome,48,.01); ball((ax,ay,az+.2),.085,chrome)
an=math.radians(fa); d=Vector((math.sin(an),0,math.cos(an))); p=Vector((ax,ay,az+.2)); segs=6
for i in range(segs):
    q=p+d*ln/segs; r=.052-.0065*i; cyl(p,q,r,r,chrome,40,.004); p=q
ball(p+d*.03,.055,chrome)
# ---------- leather handle: a stitched strap between two hinged chrome loops
hx,hs,hr,ht=L['handle']; hy=DEPTH*.42; top=H*U+TOP; mid=X(W*hx)
def strap(t):
    "the strap's middle line, t from -1 to 1: flat on top, turning down at the ends"
    return Vector((mid+hs*.40*t,hy,top+hr-hr*.40*abs(t)**2.6))
def across(t):
    d=(strap(min(1,t+.01))-strap(max(-1,t-.01))).normalized(); return Vector((-d.z,0,d.x))
bm=bmesh.new(); steps=64; loops=[]; sect=rr(-.5,-.5,1,1,.28,6)
for i in range(steps+1):
    t=-1+2*i/steps; c0,u=strap(t),across(t); slim=1-.30*abs(t)**5
    loops.append([bm.verts.new(c0+u*(b*ht*slim)+Vector((0,a*ht*1.5,0))) for a,b in sect])
n=len(sect)
for a,b in zip(loops,loops[1:]):
    for i in range(n): bm.faces.new((a[i],a[(i+1)%n],b[(i+1)%n],b[i]))
bm.faces.new(loops[0]); bm.faces.new(loops[-1]); obj('strap',bm,leather,0,4,True,False)
ns_=int(hs*.8/(ht*.42))
for i in range(ns_):
    t=-.93+1.86*(i+.5)/ns_
    for side in (-.27,.27):
        c0,u=strap(t),across(t); d=Vector((u.z,0,-u.x)); q=c0+u*(ht*side)+Vector((0,-ht*.745,0)); g=ht*.13
        cyl(q-d*g,q+d*g,ht*.042,ht*.042,thread,10); 
def tube(pts,r,m):
    for a,b in zip(pts,pts[1:]): cyl(a,b,r,r,m,24)
    for p_ in pts: ball(p_,r,m)
for sgn in (-1,1):
    e=strap(sgn); foot=Vector((mid+sgn*hs*.5,hy,top+ht*.42)); r_=ht*.17; wd_=ht*.95
    tube([foot+Vector((0,-wd_,0)),e+Vector((-sgn*ht*.1,-wd_,0)),e+Vector((-sgn*ht*.1,wd_,0)),foot+Vector((0,wd_,0)),foot+Vector((0,-wd_,0))],r_,chrome)
    # the strap's end folds round the loop
    cyl(e+Vector((-sgn*ht*.1,-ht*.72,0)),e+Vector((-sgn*ht*.1,ht*.72,0)),ht*.42,ht*.42,leather,40,.02)
    bm=bmesh.new(); bmesh.ops.create_cube(bm,size=1); bmesh.ops.scale(bm,verts=bm.verts,vec=(ht*2.7,ht*2.4,ht*.26)); o=obj('foot',bm,chrome,ht*.1); o.location=(foot.x+sgn*ht*.35,hy,top+ht*.1)
    cyl(foot+Vector((0,-ht*.75,0)),foot+Vector((0,ht*.75,0)),ht*.32,ht*.32,chrome,32,.01)
# ---------- room
built=list(sc.collection.objects)
bpy.ops.mesh.primitive_plane_add(size=80,location=(0,0,-.13)); floor=bpy.context.object; floor.data.materials.append(table)
wall=mat('wall',(.075,.058,.038),0,.9); n=N(wall,'ShaderNodeTexNoise'); n.inputs['Scale'].default_value=1.5; bp=N(wall,'ShaderNodeBump'); bp.inputs['Strength'].default_value=.12; lk(wall,n.outputs[0],bp.inputs['Height']); lk(wall,bp.outputs[0],P(wall).inputs['Normal'])
bpy.ops.mesh.primitive_plane_add(size=80,location=(0,DEPTH+2.2,0),rotation=(math.radians(90),0,0)); back=bpy.context.object; back.data.materials.append(wall)
# The room picture has the radio's shadow and reflection but not the radio; the others, the reverse.
for o in ([*built] if ROOM else [floor,back]): o.visible_camera=False
def area(loc,tgt,size,power,col=(1,1,1),sy=None):
    l=bpy.data.lights.new('a','AREA'); l.energy=power; l.color=col; l.size=size; l.shape='RECTANGLE'; l.size_y=sy or size; o=bpy.data.objects.new('a',l); o.location=loc; o.rotation_euler=(Vector(tgt)-Vector(loc)).to_track_quat('-Z','Y').to_euler(); sc.collection.objects.link(o)
c=(0,0,H*U/2); k=L['light']; ex=W*U/2-1.73
area((-5-ex,-6,H*U+4.5),c,3.5,600*k,(1,.90,.76)); area((6+ex,-5,H*U*.6),c,1.6,130*k,(.78,.88,1),5); area((1.5,DEPTH+.6,H*U+4.5),(0,DEPTH*.4,H*U),2.5,230*k,(1,.82,.6))
area((0,-13,H*U*.5),c,12,300*k,(1,.93,.84),9)
wd=bpy.data.worlds.new('w'); sc.world=wd; wd.use_nodes=True; wd.node_tree.nodes['Background'].inputs[0].default_value=(.55,.5,.45,1); wd.node_tree.nodes['Background'].inputs[1].default_value=.45
# ---------- camera: looks straight at the front from above, shifted, so the front stays a true rectangle
cxo,D,up_=L['cam']; cam=bpy.data.cameras.new('c'); co=bpy.data.objects.new('c',cam); sc.collection.objects.link(co); sc.camera=co
camz=H*U+up_; camx=cxo; co.location=(camx,-D,camz); co.rotation_euler=(math.radians(90),0,0)
fw,fh=(SW*G.ROOM[0],SH*G.ROOM[1]) if ROOM else (SW,SH); big=max(fw,fh)*U; cam.sensor_fit='AUTO'; cam.sensor_width=36; cam.lens=36*D/big
ccx=(SW/2-OX-W/2)*U; ccz=(H-(SH/2-OY))*U; cam.shift_x=(ccx-camx)/big; cam.shift_y=(ccz-camz)/big; cam.clip_end=200
sc.render.engine='CYCLES'; cy=sc.cycles; cy.samples=spp; cy.use_denoising=True; cy.max_bounces=6; cy.caustics_reflective=False; cy.caustics_refractive=False; sc.render.use_persistent_data=False
sc.render.resolution_x=round(fw*scale); sc.render.resolution_y=round(fh*scale); sc.render.film_transparent=not ROOM; sc.view_settings.view_transform='Standard'; sc.view_settings.look='None'; sc.view_settings.exposure=-.1
if what.startswith('wheel'):
    x,y,w,h=G.export(L)['wheel']; x-=4; y-=4; w+=8; h+=8; sc.render.use_border=True; sc.render.use_crop_to_border=False
    sc.render.border_min_x,sc.render.border_max_x=x/SW,(x+w)/SW; sc.render.border_min_y,sc.render.border_max_y=1-(y+h)/SH,1-y/SH
sc.render.filepath=out; bpy.ops.render.render(write_still=True)
