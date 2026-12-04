#!/usr/bin/env python3
"""Every call in the compiled app that Android 11 (minSdk 30) doesn't have, from the SDK's api-versions.xml.
A call that is guarded by a Build.VERSION.SDK_INT check is listed in tools/api-allowed.txt; anything else fails the build,
because on an older phone it crashes the moment it runs (found the hard way: Acta and the Encyclopedia on Android 11).
  tools/apicheck.py           (run by build.sh)      tools/apicheck.py --list    (everything newer, guarded or not)"""
import os,re,subprocess,sys,glob,xml.etree.ElementTree as ET
root=ET.parse(os.path.join(os.environ.get('ANDROID_HOME', os.path.expanduser('~/Android/Sdk')), 'platforms/android-36/data/api-versions.xml')).getroot()
cls={}
def lvl(s): return int(float(s.split('.')[0])) if s else None
for c in root:
    cs=lvl(c.get('since')) or 1
    m={}
    for e in c:
        if e.tag in('method','field'):
            m[e.get('name')]=lvl(e.get('since')) or cs
    sup=[e.get('name') for e in c if e.tag in('extends','implements')]
    cls[c.get('name')]=(cs,m,sup)
def find(owner,name,seen=None):
    seen=seen or set()
    if owner in seen or owner not in cls: return None
    seen.add(owner)
    cs,m,sup=cls[owner]
    if name in m: return max(m[name],0), owner
    for s in sup:
        r=find(s,name,seen)
        if r: return r
    return None
files=glob.glob('build/classes/com/herbarium/home/*.class')
out=subprocess.run(['javap','-c','-p']+files,capture_output=True,text=True).stdout
sup={}
for blk in re.finditer(r'(?:class|interface) (com\.herbarium\S+?)(?:<.*?>)? extends (\S+?)(?:<.*?>)?(?: implements .*)? \{', out):
    sup[blk.group(1).replace('.','/')]=blk.group(2).replace('.','/')
def resolve(o):
    n=0
    while o.startswith('com/herbarium') and n<10:
        o=sup.get(o); n+=1
        if o is None: return None
    return o if o.startswith(('android/','java/','javax/')) else None
cur=None;meth=None;hits=set()
for line in out.splitlines():
    m=re.match(r'^(?:.* )?(?:class|interface) (com\.herbarium\S+)',line)
    if m: cur=m.group(1); continue
    if re.match(r'^  \S.*\(.*\).*;$',line) or re.match(r'^  static \{\};',line): meth=line.strip(); continue
    m=re.search(r'// (?:Interface)?(Method|Field) ([\w/$]+)\.("?[\w<>$]+"?):(\S+)',line)
    if m:
        kind,owner,name,desc=m.groups(); name=name.strip('"')
        owner=resolve(owner)
        if owner is None: continue
        if owner in cls and cls[owner][0]>30: hits.add((cls[owner][0],owner,'<class>',cur,meth)); continue
        key=name+(desc if kind=='Method' else '')
        r=find(owner,key)
        if r and r[0]>30: hits.add((r[0],owner,key,cur,meth))
    m=re.search(r'// class ([\w/$]+)',line)
    if m and m.group(1) in cls and cls[m.group(1)][0]>30: hits.add((cls[m.group(1)][0],m.group(1),'<class>',cur,meth))

# d8 backports some newer java.* methods (Math.floorMod and friends), so those are fine on Android 11
BACKPORTED = ('java/lang/Math', 'java/lang/StrictMath', 'java/util/Objects', 'java/lang/Long', 'java/lang/Integer', 'java/lang/Character')
found = sorted(h for h in hits if h[1] not in BACKPORTED)
allowed = set()
try:
    for l in open('tools/api-allowed.txt'):
        l = l.strip()
        if l and not l.startswith('#'): allowed.add(l)
except OSError: pass
new = [h for h in found if f"{h[1]} {h[2]} {h[3]}" not in allowed]
if '--list' in sys.argv:
    for h in found: print(f"{h[1]} {h[2]} {h[3]}")
    sys.exit(0)
if new:
    print("api: calls newer than Android 11 (minSdk 30). Guard each with Build.VERSION.SDK_INT, then add it to tools/api-allowed.txt:")
    for h in new: print(f"  Android API {h[0]}: {h[1]}.{h[2]} in {h[3]}: {h[4]}")
    sys.exit(1)
print(f"api: nothing newer than Android 11 unguarded ({len(found)} guarded calls known)")

