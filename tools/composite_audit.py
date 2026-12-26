"""Audyt reguly CompositeGuard (bez zmiany regul): proba 30 (tools/lexicon/composite_sample30.tsv) + cala baza PL.

Uzycie (z katalogu repo, JAVA_HOME ustawione na JDK Android Studio):
    python tools/composite_audit.py [plik_wynikowy] [plik_bazy_pl_wzgledem_app]
Domyslnie: wynik w tools/out/composite-*/composite_audit.txt, baza ../tools/out/off_pl_v3.tsv.gz.
Dziala przez test JUnit CompositeAuditTest (zmienna BIOOS_COMPOSITE_AUDIT); wynik to ten sam format co dawny audyt.
"""
import os
import tempfile
import subprocess
import sys

root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
out = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else os.path.join(root, "tools", "out", "composite_audit.txt"))
pl = sys.argv[2] if len(sys.argv) > 2 else "../tools/out/off_pl_v3.tsv.gz"
parent = os.path.dirname(out)
os.makedirs(parent, exist_ok=True)
out = os.path.join(tempfile.mkdtemp(prefix="composite-", dir=parent), os.path.basename(out))
print(out)
env = dict(os.environ, BIOOS_LAB="1", BIOOS_LAB_NETWORK="0", BIOOS_COMPOSITE_AUDIT=out, BIOOS_PL_FILE=pl)
gradlew = "gradlew.bat" if os.name == "nt" else "./gradlew"
cmd = [os.path.join(root, gradlew), "testDebugUnitTest", "--tests", "com.bioos.domain.products.CompositeAuditTest", "--rerun-tasks", "-q"]
r = subprocess.run(cmd, cwd=root, env=env)
if r.returncode != 0:
    sys.exit(r.returncode)
sys.stdout.reconfigure(encoding="utf-8")
print(open(out, encoding="utf-8").read())
