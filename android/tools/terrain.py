"""Add Mapzen elevation samples to a new pack. Requires Pillow."""
import math,sys,os,struct,zipfile,concurrent.futures,urllib.request,io,datetime
from PIL import Image
folder, archive=sys.argv[1:]
os.makedirs(folder, exist_ok=True)
def fetch(key):
    x,y=key
    name=f'dem_{x}_{y}'
    path=folder+'/'+name
    if os.path.exists(path):return name,open(path,'rb').read()
    for attempt in range(3):
        try:
            with urllib.request.urlopen(f'https://s3.amazonaws.com/elevation-tiles-prod/terrarium/9/{x}/{y}.png',timeout=20) as f:
                img=Image.open(io.BytesIO(f.read())).convert('RGB')
            assert img.size==(256,256)
            data=struct.pack('>65536H',*[r*256+g for r,g,b in img.getdata()])
            open(path,'wb').write(data)
            return name,data
        except Exception as exc:
            if attempt==2:print(name,exc,flush=True)
    return name,None
with zipfile.ZipFile(archive,'a',zipfile.ZIP_DEFLATED) as z:
    keys=set()
    for tile in z.namelist():
        if not tile.startswith('-'):continue
        a,b=map(int,tile.split('_'))
        for lat in (a*.025-.03,a*.025+.055):
            for lon in (b*.025-.03,b*.025+.055):
                if 165<lon<180 and -48<lat<-33: keys.add((int((lon+180)/360*512),int((1-math.asinh(math.tan(math.radians(lat)))/math.pi)*256)))
    print('terrain',len(keys),flush=True)
    with concurrent.futures.ThreadPoolExecutor(6) as pool:
        for name,data in pool.map(fetch,sorted(keys)):
            if data is not None:z.writestr(name,data)
    z.writestr('terrain.txt','Mapzen Terrain Tiles via registry.opendata.aws/terrain-tiles, accessed '+str(datetime.date.today())+'. Global SRTM data courtesy of NASA JPL. Global ETOPO1 data courtesy of NOAA. See https://github.com/tilezen/joerd/blob/master/docs/attribution.md')
