"""python pack.py new-zealand.osm.pbf NZ.zip  (osmium 4.4, Python 3.12)"""
import osmium as osm
import math, struct, sys, zipfile, json, datetime, collections
src, dst = sys.argv[1:]
tiles = collections.defaultdict(bytearray)
roads = 'motorway trunk primary secondary tertiary motorway_link trunk_link primary_link secondary_link tertiary_link unclassified residential living_street service road'.split()
grades = (91,95,98,100)
places, fuel, cameras, rules = [], [], [], []
counts = collections.Counter()
barriers = set()
def valid(t):
    return t.get('highway') in roads and t.get('service') not in ('driveway','parking_aisle','emergency_access') and t.get('area')!='yes'
def allowed(t):
    return next((t[k] for k in ('motorcycle','motor_vehicle','vehicle','access') if k in t),'yes') in ('yes','permissive','designated','customers')
def point(loc):
    return round(loc.lat*1e6),round(loc.lon*1e6)
def tile(p):
    return '%d_%d'%(p[0]//25000,p[1]//25000)
def station(t,p):
    if t.get('amenity')=='fuel' and allowed(t) and t.get('disused')!='yes':
        fuel.append([*p,t.get('name') or t.get('brand') or 'Fuel station',[g for g in grades if t.get('fuel:octane_'+str(g))=='yes'],t.get('opening_hours','')])
for o in osm.FileProcessor(src,osm.osm.WAY | osm.osm.RELATION):
    if o.is_way():
        if valid(o.tags): counts.update(n.ref for n in o.nodes)
    elif o.tags.get('type')=='restriction':
        def member(role):
            return [m.ref for m in o.members if m.role==role]
        if 'motorcycle' in o.tags.get('except','').split(';'): continue
        via=next((m.ref for m in o.members if m.role=='via' and m.type=='n'),0)
        targets=member('to') if via else member('via')[:1]
        for a in member('from'):
            for b in targets:
                rules.append([via,a,b, bool(via and o.tags.get('restriction:motorcycle',o.tags.get('restriction','')).startswith('only_'))])
print('road vertices',len(counts),flush=True)
class Writer(osm.SimpleHandler):
    def node(self,n):
        t=n.tags
        if not len(t) or not n.location.valid(): return
        p=point(n.location)
        if t.get('barrier') and (not allowed(t) or t.get('barrier') in ('bollard','block','cycle_barrier','bus_trap','jersey_barrier','stile','lift_gate','gate')):
            barriers.add(n.id)
        if t.get('place') in ('city','town','village','suburb','hamlet','locality') and t.get('name'):
            places.append([*p,t['name']])
        if t.get('highway')=='speed_camera': cameras.append(p)
        station(t,p)
    def way(self,w):
        t=w.tags
        road=valid(t)
        building=t.get('building') not in (None,'no')
        if not (road or building or t.get('amenity')=='fuel'): return
        if len(w.nodes)<2 or len(w.nodes)>10000 or not all(n.location.valid() for n in w.nodes): return
        ps=[point(n.location) for n in w.nodes]
        if t.get('amenity')=='fuel': station(t,tuple(round(sum(a)/len(ps)) for a in zip(*ps)))
        if road:
            h=roads.index(t['highway'])
            oneway=t.get('oneway:motorcycle',t.get('oneway','yes' if t.get('junction')=='roundabout' or h==0 else 'no'))
            direction={'alternating':3,'yes':1,'1':1,'true':1,'-1':2,'no':3,'0':3,'false':3}.get(oneway,0)
            if not allowed(t) or any(k.endswith(':conditional') and k.split(':')[0] in ('access','vehicle','motor_vehicle','motorcycle','oneway') for k in dict(t)): direction=0
            speed=t.get('maxspeed','')
            limit=int(speed) if speed.isdecimal() and 0<int(speed)<=110 and not any(k.startswith('maxspeed:') and k!='maxspeed:type' for k in dict(t)) else 0
            surface=t.get('surface','')
            gravel=surface not in ('','asphalt','paved','concrete','concrete:plates','concrete:lanes','paving_stones','chipseal')
            name=(t.get('name') or t.get('ref') or '').encode()[:240]
            i=0
            for j in range(1,len(ps)):
                n=w.nodes[j].ref
                if j<len(ps)-1 and counts[n]==1 and n not in barriers and tile(ps[i])==tile(ps[j]) and j-i<60: continue
                start=w.nodes[i].ref
                flags=(0 if start in barriers or n in barriers else direction) | (4 if gravel else 0) | (8 if t.get('junction')=='roundabout' else 0)
                data=struct.pack('>BBBBqqqB',h,flags,limit,len(name),w.id,start,n,j-i+1)+name+b''.join(struct.pack('>ii',*p) for p in ps[i:j+1])
                for k in {tile(p) for p in ps[i:j+1]}: tiles[k].extend(data)
                i=j
        elif building and 4<=len(ps)<=180 and ps[0]==ps[-1]:
            try: height=float(t.get('height','').rstrip(' m')) if t.get('height') else float(t.get('building:levels','0'))*3
            except ValueError: height=0
            if not math.isfinite(height): height=0
            # Store signed offsets from the first corner, in microdegrees.
            a,b=ps[0]
            if any(abs(x-a)>32767 or abs(y-b)>32767 for x,y in ps): return
            tiles[tile(ps[0])].extend(struct.pack('>BBBi i',255,min(250,max(0,round(height))),len(ps),a,b)+b''.join(struct.pack('>hh',x-a,y-b) for x,y in ps[1:]))
writer=Writer()
writer.apply_file(src,locations=True,idx='sparse_mem_array', filters=[osm.filter.EmptyTagFilter()])
print('tiles',len(tiles),'places',len(places),'cameras',len(cameras),'fuel',len(fuel),collections.Counter(g for f in fuel for g in f[3]),flush=True)
with zipfile.ZipFile(dst,'w',zipfile.ZIP_DEFLATED,compresslevel=4) as z:
    z.writestr('NOTICE.txt','Map data © OpenStreetMap contributors, ODbL 1.0 https://www.openstreetmap.org/copyright via Geofabrik NZ. Derived database under ODbL 1.0. See android/tools/pack.py.')
    z.writestr('index.json',json.dumps(dict(version=1,date=osm.io.Reader(src).header().get('osmosis_replication_timestamp')[:10],places=places,cameras=cameras,fuel=fuel,rules=rules),ensure_ascii=False))
    for k,v in sorted(tiles.items()): z.writestr(k,v)
