"""Run from android/ with an extracted signs.tsv. Sign data is local to the APK."""
import sys,zipfile,pathlib,hashlib,collections
P=pathlib.Path
dest=P("app/src/main/assets/nz.zip")
raw=P(sys.argv[1]).read_text().splitlines()+P("tools/nzta.tsv").read_text().splitlines()+P("tools/schools.tsv").read_text().splitlines()
counts=collections.Counter()
for row in raw:
    a,b,k,v,d=row.split('\t')
    assert -55<float(a)<-27 and (160<float(b)<=180 or -180<float(b)<-170)
    assert -1<=int(d)<360 and 0<=int(v)<=110
    counts[k]+=1
print("Bundled advisories",counts)
for k in ['rail','advice','stop','give_way','grounds','school','spot','red','speed']:
    assert counts[k]>0,k
with zipfile.ZipFile(dest,'a',compression=zipfile.ZIP_DEFLATED) as z:
    assert 'advisories.tsv' not in z.namelist()
    z.writestr('advisories.tsv','\n'.join(raw)+'\n')
    z.writestr('ROAD-NOTICE.txt','© OpenStreetMap contributors (ODbL 1.0), via Geofabrik. School variable zones © Auckland Transport (2025). Fixed safety camera locations and average speed camera information © NZ Transport Agency Waka Kotahi. Data adapted for route matching. See android/README.md for sources and caveats.')
with dest.open('rb') as f:
    dest.with_suffix(".sha256").write_text(hashlib.file_digest(f,'sha256').hexdigest()+'\n')
