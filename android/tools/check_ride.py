"""Android emulator smoke test. Only run on the disposable CI emulator."""
import re
import subprocess
import time
import xml.etree.ElementTree as XML

def adb(*args):
    return subprocess.check_output(["adb", "-e", *args], text=True, timeout=25).strip()

buttons={}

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
        # A cold boot can temporarily stall the emulator launcher.
        if any("Pixel Launcher isn" in el.get("text","") for el in xml.iter("node")):
            choice=next((e for e in xml.iter("node") if e.get("text")=="Wait"),None)
            if choice is not None:
                x,y,xx,yy=map(int,re.findall(r"\d+",choice.get("bounds")))
                adb("shell","input","tap",str((x+xx)//2),str((y+yy)//2))
                continue
        # Store bounds while the simulation is paused. A continuously changing
        # display will not always reach UIAutomator's idle condition.
        for el in xml.iter("node"):
            if el.get("text") in ("Chase","Play","Close preview"):
                x,y,xx,yy=map(int,re.findall(r"\d+",el.get("bounds")))
                buttons[el.get("text")]=[str((x+xx)//2),str((y+yy)//2)]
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
print(adb("shell","am","start","-W","-n","nz.motonz.rider/nz.motonz.MainActivity"))
wait_for("View ride",tap=True)
def screenshot(name):
    import base64
    png=subprocess.check_output(["adb","-e","exec-out","screencap","-p"],timeout=15)
    jpg=subprocess.check_output(["convert","png:-","-resize","430x900>","-quality","82","jpeg:-"],input=png)
    data=base64.b64encode(jpg).decode()
    for i in range(0,len(data),3200):
        print("QA-"+name+" "+data[i:i+3200],flush=True)

wait_for("Compare rides",tap=True)
wait_for("Select Original")
time.sleep(6)
screenshot("compare")
wait_for("Preview here",tap=True)
wait_for("Play")
wait_for("Close preview",tap=True)
wait_for("Close comparison",tap=True)
wait_for("Preview",tap=True)
wait_for("Play",tap=True)
time.sleep(4)
screenshot("chase")
time.sleep(5)
screenshot("bend")
time.sleep(5)
adb("shell","input","tap",*buttons["Chase"])
time.sleep(2)
screenshot("aerial")
adb("shell","input","tap",*buttons["Play"])
wait_for("Play")
adb("shell","input","swipe","480","830","670","830","410")
time.sleep(2)
screenshot("orbit")
wait_for("Close preview",tap=True)
wait_for("Start ride",tap=True)
wait_for("NEXT MANOEUVRE",gps=True)
screenshot("live")
wait_for("Auto dim",tap=True,gps=True)
wait_for("Preview black screen",tap=True,gps=True)
wait_for("Restore ride map",gps=True)
screenshot("black")
raw=subprocess.check_output(["adb","-e","exec-out","screencap","-p"],timeout=20)
black=float(subprocess.check_output(["convert","png:-","-colorspace","gray","-threshold","0","-format","%[fx:1-mean]","info:"],input=raw))
print("Pure black pixel fraction",black)
assert black>.89
adb("shell","input","tap","500","950")
wait_for("Auto dim",gps=True)
screenshot("restored")
wait_for("End ride",tap=True,gps=True)
wait_for("End",tap=True)
wait_for("View ride")
wait_for("Map and ride settings",tap=True)
wait_for("Last ride",tap=True)
wait_for("Done")
screenshot("report")
wait_for("Done",tap=True)
wait_for("Spoken guidance",tap=True)
wait_for("Apply",tap=True)
wait_for("Average speed demo",tap=True)
wait_for("Play",tap=True)
time.sleep(15)
screenshot("zone")
adb("shell","input","tap",*buttons["Play"])
wait_for("Play")
print("Verified first install, featured ride, location match, guidance and end ride")
log=adb("logcat","-d","-s","MotoFrame:I")
print(log)
samples=re.findall(r"sim=true fps10=(\d+) frames=(\d+) moved=(\d+).*?bankDeg=(\d+)",log)
assert samples and max(int(r[2]) for r in samples)>12, "No animation between GPS updates"
assert max(int(r[3]) for r in samples)>3, "No visible lean through bends"
assert "Switching to the 2D map" not in log and "Map preparation failed" not in log
