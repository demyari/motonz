"""Extract NZ search entries and basemap geometry from the same PBF as the router."""
import osmium as o,sys,collections,os
src,folder=sys.argv[1:]
os.makedirs(folder,exist_ok=True)
def out(name):return open(os.path.join(folder,name),'w',buffering=512*1024)
rows,addresses,lines=map(out,['places','addresses','lines'])
def clean(s):return ' '.join(s.split())[:128]
def entry(t,y,x):
    street=t.get("addr:street")
    num=t.get("addr:housenumber")
    if street and num:
        print(clean(num),clean(street),clean(t.get('addr:suburb') or t.get('addr:city','')),y,x,sep='\t',file=addresses)
    a=t.get('amenity','')
    name=t.get('name') or t.get('brand','')
    typ=t.get('place') or a or t.get('tourism') or t.get('shop') or t.get('leisure') or t.get('natural') or t.get('office') or t.get('historic') or t.get('craft') or t.get('aeroway') or t.get('railway') or t.get('building') or t.get('landuse') or t.get('sport') or t.get('man_made') or ''
    if t.get('highway') in ('motorway','trunk','primary','secondary','tertiary','residential','unclassified','living_street','service','road'):typ='street'
    if not name and typ in ('fuel','viewpoint','toilets','picnic_site','camp_site','parking','charging_station'):name=typ.replace('_',' ').title()
    if not name or not typ or typ in ('yes','bench','waste_basket','house','apartments','bus_stop','platform','residential','post_box','tree','parking_space'):return
    if typ=='fuel':name=t.get('name') or t.get('brand') or 'Fuel station'
    alias=' '.join(filter(None,(t.get('brand'),t.get('alt_name'),t.get('name:mi'),t.get('ref'))))
    print(clean(name),clean(typ),y,x,clean(alias),clean(t.get('addr:suburb') or t.get('addr:city','')),sep='\t',file=rows)
keys=['name','brand','addr:housenumber','amenity','natural','landuse','waterway','leisure','tourism','aeroway','place']
for el in o.FileProcessor(src,o.osm.NODE|o.osm.WAY).with_locations('sparse_mem_array').with_filter(o.filter.KeyFilter(*keys)):
    if el.is_node():
        if not el.location.valid():continue
        entry(el.tags,round(el.location.lat*1e6),round(el.location.lon*1e6))
    else:
        t=dict(el.tags)
        if not el.nodes: continue
        pt=el.nodes[len(el.nodes)//2].location
        if not pt.valid():continue
        if 'name' in t or 'addr:housenumber' in t or 'amenity' in t or 'tourism' in t:
            if el.is_closed() and len(el.nodes)<400 and 'highway' not in t:
                ps=[(v.lat,v.lon) for v in el.nodes if v.location.valid()]
                y,x=[sum(k)/len(ps) for k in zip(*ps)]
            else:y,x=pt.lat,pt.lon
            entry(t,round(y*1e6),round(x*1e6))
        n=t.get("natural","")
        typ=1 if n=='coastline' else 2 if n in ('water','bay') or t.get('waterway')=='riverbank' else 3 if n in ('wood','scrub','forest') or t.get('landuse') in ('forest','recreation_ground') or t.get('leisure') in ('park','nature_reserve','golf_course') else 4 if t.get('waterway')=='river' else 0
        if typ and (typ in (1,4) or el.is_closed()):
            print(typ,*(f'{v.lon:.5f},{v.lat:.5f}' for v in el.nodes if v.location.valid()),file=lines)
rows.close();addresses.close();lines.close()
