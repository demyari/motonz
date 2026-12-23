"""Simplified map geometry for the overview at regional scales."""
import sys,os,zipfile,math,collections,struct
from shapely.geometry import LineString,box,Polygon,MultiLineString
from shapely.ops import linemerge
src=zipfile.ZipFile(sys.argv[1])
os.chdir(sys.argv[2])
tiles=collections.defaultdict(bytearray)
def save(kind,coords,key):
 data=[(round(x*1e5),round(y*1e5)) for x,y in coords]
 if len(data)<2:return
 tiles[key].extend(struct.pack('>BI',kind,len(data))+b''.join(struct.pack('>ii',x,y) for x,y in data))
def tile(kind,geom):
 if geom.is_empty:return
 a,b,c,d=geom.bounds
 if c<165 or a>180 or d<-48 or b>-33:return
 for i in range(math.floor(a*4),math.floor(c*4)+1):
  for j in range(math.floor(b*4),math.floor(d*4)+1):
   key=f'{i}_{j}'
   part=geom if a*4>=i and b*4>=j and c*4<i+1 and d*4<j+1 else geom.intersection(box(i/4,j/4,(i+1)/4,(j+1)/4))
   for g in getattr(part,'geoms',[part]):
    if g.is_empty:continue
    if g.geom_type=='Polygon':
     save(kind,g.exterior.coords,key)
     if kind==1:
      for hole in g.interiors:save(2,hole.coords,key)
    if g.geom_type=='LineString' and kind>=4:save(kind,g.coords,key)
coasts=[]
for row in open('lines'):
 cat,*pairs=row.split()
 if len(pairs)<2:continue
 points=[tuple(map(float,p.split(','))) for p in pairs]
 if cat=='1':coasts.append(points);continue
 if cat=='4':
  tile(4,LineString(points).simplify(.00045));continue
 if len(points)<4:continue
 g=Polygon(points)
 if g.area<.000005:continue
 g=g.simplify(.00035,preserve_topology=False)
 if not g.is_valid:g=g.buffer(0)
 tile(int(cat),g)
shores=linemerge(MultiLineString(coasts))
for ring in shores.geoms:
 if len(ring.coords)<4:continue
 if not ring.is_closed and ring.length>.5:print('Open coast',ring.bounds,flush=True)
 if not ring.is_closed:continue
 g=Polygon(ring)
 if g.area<.000005:continue
 g=g.simplify(.00035,preserve_topology=False)
 if g.area>1:print('Land',g.area,g.bounds,flush=True)
 if not g.is_valid:g=g.buffer(0)
 tile(1,g)
print('topography',len(tiles),flush=True)
seen=set()
for k in src.namelist():
 if not k.startswith('-'):continue
 d=src.read(k); i=0
 while i<len(d):
  if d[i]==255:i+=11+4*(d[i+2]-1);continue
  kind,flags,limit,n,w,a,b,N=struct.unpack_from('>BBBBqqqB',d,i)
  i+=29+n
  pos=i;i+=8*N
  if kind>10 or flags&3==0:continue
  if (w,a,b) in seen: continue
  seen.add((w,a,b))
  pts=[(x/1e6,y/1e6) for y,x in struct.iter_unpack('>ii',d[pos:i])]
  line=LineString(pts)
  if line.length<.0006 and kind==10:continue
  tile(5 if kind in (0,1,5,6) else 6 if kind in (2,3,7,8) else 7,line.simplify(.00020))
with zipfile.ZipFile('view.zip','w',zipfile.ZIP_DEFLATED) as z:
 for k,v in tiles.items():z.writestr('view/'+k,v)
print('done',len(seen),flush=True)
