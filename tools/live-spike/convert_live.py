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
    if not base.upper().startswith("L") or ext.lower() in (".txt", ".tsv"): continue
    nr = int("".join(ch for ch in base if ch.isdigit()))
    out = os.path.join(dst, "%02d.wav" % nr)
    subprocess.run([ff, "-y", "-loglevel", "error", "-i", os.path.join(src, f), "-ac", "1", "-ar", "16000", "-sample_fmt", "s16", "-af", "adelay=500:all=1,apad=pad_dur=1.5", out], check=True)
    print(f, "->", out)
