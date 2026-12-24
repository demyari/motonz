"""AT 2025 SchoolVariableZones, approximate approaches only. No live activation data."""
import urllib.request,urllib.parse,json
api='https://services2.arcgis.com/JkPEgZJGxhSjYOo0/ArcGIS/rest/services/VraiableSpeedZones2025/FeatureServer/0/query?'
points=set()
query=urllib.parse.urlencode({'where':'1=1','returnGeometry':'true','outSR':4326,'outFields':'schoolname','f':'json'})
with urllib.request.urlopen(api+query,timeout=35) as r:
    data=json.load(r)
if 'error' in data:raise ValueError(data['error'])
assert not data.get("exceededTransferLimit")
for row in data['features']:
    for path in row['geometry']['paths']:
        for lon,lat,*_ in (path[0],path[-1]):
            assert -38<lat<-35 and 173<lon<176
            points.add((round(lat,6),round(lon,6)))
for a,b in sorted(points):print(a,b,"school",0,-1,sep='\t')
assert points
