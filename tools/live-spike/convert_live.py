"""Konwersja nagrań użytkownika (m4a/mp3/ogg/opus/wav…) do 16 kHz mono PCM 16-bit WAV, z wypełnieniem 0,5 s ciszy na początku i 1,5 s na końcu.
Użycie: python -I -X utf8 tools/live-spike/convert_live.py <katalog_nagran> <katalog_wyjsciowy>   (pliki L01…L10 z dowolnym rozszerzeniem)
ffmpeg: z pakietu imageio-ffmpeg zainstalowanego POZA repozytorium (C:\Gry\BioOS-eval\pylib)."""
import os, subprocess, sys
sys.path.insert(0, os.environ.get("BIOOS_PYLIB", r"C:\Gry\BioOS-eval\pylib"))
import imageio_ffmpeg
ff = imageio_ffmpeg.get_ffmpeg_exe()
src, dst = sys.argv[1], sys.argv[2]; os.makedirs(dst, exist_ok=True)
for f in sorted(os.listdir(src)):
    base, ext = os.path.splitext(f)
    prefix = base[:1].upper()
    if prefix not in ("L", "C", "W", "N") or ext.lower() in (".txt", ".tsv", ".md"): continue
    digits = "".join(ch for ch in base if ch.isdigit())
    if not digits: continue
    nr = int(digits)
    # L: nazwa liczbowa jak w harnessie (01.wav) i dopełnienie ciszą (0,5 s z przodu, 1,5 s z tyłu); C/W/N: nazwa z prefiksem, bez dopełnienia
    out = os.path.join(dst, ("%02d.wav" % nr) if prefix == "L" else ("%s%02d.wav" % (prefix, nr)))
    af = ["-af", "adelay=500:all=1,apad=pad_dur=1.5"] if prefix == "L" else []
    subprocess.run([ff, "-y", "-loglevel", "error", "-i", os.path.join(src, f), "-ac", "1", "-ar", "16000", "-sample_fmt", "s16"] + af + [out], check=True)
    print(f, "->", out)
