"""Build an ODbL place index. Run after explore.py with its output folder."""
import sys,os,zipfile,re,unicodedata,collections,functools,math
from scipy.spatial import cKDTree
os.chdir(sys.argv[1])
@functools.lru_cache(250000)
def norm(s):
 return re.sub('[^a-z0-9]+','',unicodedata.normalize('NFD',s.lower()))
def fields(line):return line.rstrip('\n').split('\t')
z=zipfile.ZipFile('lookup.zip','w',zipfile.ZIP_DEFLATED,compresslevel=6)
def emit(key,data):
 for k,v in sorted(data.items()):z.writestr(key+k,'\n'.join(sorted(v)))
 data.clear()
addr=collections.defaultdict(list)
for row in open('addresses'):
 num,st,area,y,x=fields(row)
 pref=norm(st)[:2]
 if not pref:continue
 addr[pref+norm(num)[:1]].append(f'{num}\t{st}\t{area}\t{y}\t{x}')
emit('addr/',addr)
print('address index ready',flush=True)
cities='city town village suburb hamlet locality'.split()
towns=[]
for row in open('places'):
 name,cat,y,x,alias,area=fields(row)
 if cat in cities:towns.append((name,cat,int(y),int(x)))
tree=cKDTree([(y,x*.78) for n,c,y,x in towns])
places=collections.defaultdict(list)
bycat=collections.defaultdict(list)
seen=set()
labels=[]
for row in open('places'):
 name,cat,y,x,alias,area=fields(row)
 y,x=int(y),int(x)
 if not -48000000<y<-33000000 or not 165000000<x<180000000:continue
 if cat in ['street','stop','crossing','parking','toilets','viewpoint','picnic_site'] and name=='Parking':continue
 if not area:
  dist,index=tree.query((y,x*.78),k=3)
  area=next((towns[i][0] for i in index if norm(towns[i][0])!=norm(name) and towns[i][1] in ['town','city','village']),'') if cat in cities else towns[index[0]][0]
 if cat in cities:labels.append(f'{cities.index(cat)}\t{name}\t{y}\t{x}')
 id=(name,area,cat) if cat=='street' else (name,cat,round(y/600),round(x/600))
 if id in seen:continue
 seen.add(id)
 extras=' '.join(w for w in alias.split() if norm(w) not in norm(name))
 item=f'{name}\t{cat}\t{area}\t{y}\t{x}\t{extras}'
 keys=set(norm(w)[:2] for w in (name+' '+extras).split() if len(norm(w))>=2)
 keys.add(norm(name)[:2])
 for k in keys:
  if k and k not in ('st','ro') or k==norm(name)[:2]:places[k].append(item)
 if cat in ('cafe','fuel','viewpoint','restaurant','fast_food','pub','camp_site','toilets','motorcycle','motorcycle_repair','parking','picnic_site'):
  bycat[cat].append(item)
print('unique places',len(seen),[(k,len(v)) for k,v in bycat.items()],flush=True)
emit('poi/',places);emit('type/',bycat)
z.writestr('labels','\n'.join(sorted(labels)))
z.close()
