"""Copy only known JVM test dependencies that match the bundled manifest."""
from hashlib import sha256
from pathlib import Path
import shutil
import sys
if len(sys.argv)<2:
    raise SystemExit("Usage: python3 collect_jars.py destination [cache1 cache2 ...]")
dest=Path(sys.argv[1])
dest.mkdir(exist_ok=True,parents=True)
manifest=Path(__file__).with_name("jars.sha256").read_text().splitlines()
roots=[Path(v).expanduser() for v in sys.argv[2:]] or [Path.home()/".gradle/caches/modules-2/files-2.1",Path.home()/".m2/repository"]
wanted={line.split()[1]:line.split()[0] for line in manifest}
for name,digest in list(wanted.items()):
    target=dest/name
    if target.exists():
        if target.is_file() and sha256(target.read_bytes()).hexdigest()==digest: del wanted[name]
        else: raise SystemExit("Existing file does not match manifest: "+name)
for root in roots:
    if not root.is_dir(): continue
    for src in root.rglob('*.jar'):
        if src.name not in wanted or not src.is_file(): continue
        if sha256(src.read_bytes()).hexdigest()!=wanted[src.name]: continue
        with src.open('rb') as f, (dest/src.name).open('xb') as dst: shutil.copyfileobj(f,dst)
        del wanted[src.name]
        if not wanted: break
if wanted: raise SystemExit("Missing jars: "+", ".join(sorted(wanted)))
print("All manifest files present in",dest)
