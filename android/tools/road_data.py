"""Prepare local advisory files. Run at repo root with a NZ Geofabrik extract called nz.pbf."""
import sys, re, pathlib, urllib.request, collections, math
out = pathlib.Path('road-data')
out.mkdir(exist_ok=True)
if sys.argv[1]=='cameras':
    from bs4 import BeautifulSoup
    for prefix in ('www.', ''):
        try:
            page=urllib.request.urlopen('https://'+prefix+'nzta.govt.nz/travelling-on-our-roads/safety-cameras/about-safety-cameras/fixed-safety-camera-locations',timeout=35)
            doc=BeautifulSoup(page.read(),'html.parser')
            rows=[]
            for tr in doc.select('tr'):
                parts=[' '.join(c.stripped_strings) for c in tr.select('td')]
                if not parts: continue
                row=' | '.join(parts)
                if re.search(r'-[34]\d\.\d+',row):
                    print('SITE',row[:350])
                    rows.append(row)
            if len(rows)>50:
                (out/'sites.txt').write_text('\n'.join(rows)+'\n')
                break
            print(doc.title,len(rows))
        except Exception as e: print(str(e))
    sys.exit()
import osmium
signs=set()
controls={}
directed=set()
counts=collections.Counter()
def add(loc,kind,value=0,bearing=-1):
    if loc.valid():
        signs.add((round(loc.lat,6),round(loc.lon,6),kind,value,bearing))
def advisory(x):
    if x and re.fullmatch(r'[1-9]\d?(?: ?km/h)?',x): return int(x.split('k')[0])
    return 0
class Signs(osmium.SimpleHandler):
    def node(self,n):
        t=n.tags
        road=t.get('highway')
        if road in ('stop','give_way'):
            side=t.get('direction','')
            controls[n.id]=(road,side)
            counts[side]+=1
            add(n.location,road)
        if t.get('amenity')=='school': add(n.location,'grounds')
        if t.get('railway')=='level_crossing': add(n.location,'rail')
        if road=='speed_camera': add(n.location,'speed')
        if t.get('hazard') in ('curve','curves','bend','sharp_curve','dangerous_curve'): add(n.location,'bend')
        if t.get('zone:traffic')=='school' or t.get('school_zone')=='yes' or t.get('hazard') in ('school','children') or 'NZ:W16-5' in (t.get('traffic_sign') or '') or t.get('traffic_sign')=='school': add(n.location,'school')
        v=advisory(t.get('maxspeed:advisory'))
        if v:add(n.location,'advice',v)
    def way(self,w):
        t=w.tags
        if t.get("amenity")=="school":
            # School grounds are proximity cues only. Do not assign speeds.
            for node in w.nodes:
                add(node.location,'grounds')
        if not t.get('highway') or len(w.nodes)<2:return
        if t.get('highway') not in ('footway','path','cycleway','steps','pedestrian','track'):
            refs=list(w.nodes)
            for i,n in enumerate(refs):
                if n.ref not in controls:continue
                road,side=controls[n.ref]
                if side not in ('forward','backward'):continue
                a=refs[max(i-1,0)].location
                b=refs[min(i+1,len(refs)-1)].location
                if not a.valid() or not b.valid() or not n.location.valid():continue
                d=round(math.degrees(math.atan2((b.lon-a.lon)*math.cos(math.radians(a.lat)),b.lat-a.lat)))%360
                if side=='backward':d=(d+180)%360
                signs.discard((round(n.location.lat,6),round(n.location.lon,6),road,0,-1))
                add(n.location,road,0,d)
                directed.add(n.ref)
        school=t.get('zone:traffic')=='school' or t.get('school_zone')=='yes' or 'school' in (t.get('maxspeed:conditional') or '').lower() or t.get('hazard') in ('school','children')
        for i,side in [(0,':forward'),(-1,':backward')]:
            v=advisory(t.get('maxspeed:advisory'+side) or t.get('maxspeed:advisory'))
            if not school and not v:continue
            a=w.nodes[i].location
            b=w.nodes[1 if not i else -2].location
            if not a.valid() or not b.valid():continue
            d=round(math.degrees(math.atan2((b.lon-a.lon)*math.cos(math.radians(a.lat)),b.lat-a.lat)))%360
            if school:add(a,'school',0,d)
            if v:add(a,'advice',v,d)
Signs().apply_file('nz.pbf',locations=True,idx='sparse_mem_array')
print('Directional controls',len(directed),counts.most_common(5))
print('Signs',collections.Counter(x[2] for x in signs))
assert len(signs)>500
with (out/'signs.tsv').open('w') as f:
    for row in sorted(signs):print(*row,sep='\t',file=f)
