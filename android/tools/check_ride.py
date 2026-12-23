"""Android emulator smoke test. Only run on the disposable CI emulator."""
import re
import subprocess
import time
import xml.etree.ElementTree as XML

def adb(*args):
    return subprocess.check_output(["adb", "-e", *args], text=True, timeout=25).strip()

def wait_for(label, tap=False, gps=False, timeout=55):
    deadline=time.monotonic()+timeout
    fields=[]
    while time.monotonic()<deadline:
        if gps:
            # The first vertex of the bundled Hūnua route, Pukekohe.
            adb("emu","geo","fix","174.903611","-37.200660","5","10")
        time.sleep(1)
        try:
            adb("shell","uiautomator","dump","/sdcard/ride.xml")
            xml=XML.fromstring(adb("exec-out","cat","/sdcard/ride.xml"))
        except (XML.ParseError,subprocess.SubprocessError):
            continue
        fields=[]
        for el in xml.iter("node"):
            values=[el.get(k,"") for k in ("text","content-desc")]
            fields.extend(v for v in values if v)
            if any(label.casefold()==value.casefold() for value in values) and el.get("enabled")=="true":
                print("Found",label,flush=True)
                if tap:
                    x,y,xx,yy=map(int,re.findall(r"\d+",el.get("bounds")))
                    adb("shell","input","tap",str((x+xx)//2),str((y+yy)//2))
                return
    print("Visible text",fields[:45])
    raise RuntimeError("Timed out waiting for "+label)

print(adb("install","-g","app/build/outputs/apk/debug/app-debug.apk"))
print(adb("shell","am","start","-W","-n","nz.motonz.motion/nz.motonz.MainActivity"))
wait_for("View ride",tap=True)
def screenshot(name):
    import base64
    png=subprocess.check_output(["adb","-e","exec-out","screencap","-p"],timeout=15)
    jpg=subprocess.check_output(["convert","png:-","-resize","430x900>","-quality","82","jpeg:-"],input=png)
    data=base64.b64encode(jpg).decode()
    for i in range(0,len(data),3200):
        print("QA-"+name+" "+data[i:i+3200],flush=True)

wait_for("Preview",tap=True)
wait_for("Play",tap=True)
time.sleep(4)
screenshot("chase")
time.sleep(5)
screenshot("bend")
time.sleep(5)
wait_for("Chase",tap=True)
time.sleep(2)
screenshot("aerial")
wait_for("Pause",tap=True)
wait_for("Close preview",tap=True)
wait_for("Start ride",tap=True)
wait_for("NEXT MANOEUVRE",gps=True)
wait_for("End ride",tap=True,gps=True)
wait_for("End",tap=True)
wait_for("View ride")
print("Verified first install, featured ride, location match, guidance and end ride")
log=adb("logcat","-d","-s","MotoFrame:I")
print(log)
samples=re.findall(r"sim=true fps10=(\d+) frames=(\d+) moved=(\d+).*?bankDeg=(\d+)",log)
assert samples and max(int(r[2]) for r in samples)>12, "No animation between GPS updates"
assert max(int(r[3]) for r in samples)>3, "No visible lean through bends"
assert "Switching to the 2D map" not in log and "Map preparation failed" not in log
