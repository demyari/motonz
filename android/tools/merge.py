"""Append the place, address, regional basemap and route data to a fresh map pack."""
import os,zipfile,sys
dst,src=sys.argv[1:]
with zipfile.ZipFile(dst,'a',zipfile.ZIP_DEFLATED) as out:
 for z in ('view.zip','lookup.zip'):
  with zipfile.ZipFile(os.path.join(src,z)) as pack:
   for key in pack.namelist():out.writestr(key,pack.read(key))
 for i in range(5):
  out.write(os.path.join(src,'ride'+str(i)),'ride'+str(i))
