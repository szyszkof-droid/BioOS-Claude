"""Przygotowanie wariantów nagrań do spike'u live: wypełnienie (0,5 s szumu przed i 1,5 s po wypowiedzi) i domieszka szumu o zadanym SNR.
Użycie: python -I -X utf8 tools/live-spike/mixnoise.py <katalog_clean> <katalog_wyjsciowy_bazowy>
Wynik: <bazowy>/clean, pink10, pink5, white10 (16 kHz mono 16-bit). SNR liczony względem RMS części z mową (próbki > 1% pełnej skali), szum z ustalonym ziarnem.
Brak nagrań okapu/wody — używamy szumu różowego i białego (zastępniki szumu kuchennego)."""
import array, io, math, os, random, struct, sys, wave

def read(p):
    with wave.open(p, "rb") as w:
        assert w.getframerate() == 16000 and w.getnchannels() == 1 and w.getsampwidth() == 2
        a = array.array("h"); a.frombytes(w.readframes(w.getnframes())); return a

def write(p, a):
    with wave.open(p, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(16000); w.writeframes(a.tobytes())

def pink(n, rnd):
    b0 = b1 = b2 = b3 = b4 = b5 = b6 = 0.0; out = []
    for _ in range(n):                                   # filtr Paula Kellet'a
        w = rnd.gauss(0, 1)
        b0 = 0.99886 * b0 + w * 0.0555179; b1 = 0.99332 * b1 + w * 0.0750759; b2 = 0.96900 * b2 + w * 0.1538520
        b3 = 0.86650 * b3 + w * 0.3104856; b4 = 0.55000 * b4 + w * 0.5329522; b5 = -0.7616 * b5 - w * 0.0168980
        out.append(b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362); b6 = w * 0.115926
    return out

def white(n, rnd): return [rnd.gauss(0, 1) for _ in range(n)]

def rms(xs): return math.sqrt(sum(x * x for x in xs) / max(1, len(xs)))

def mix(speech, kind, snr_db, seed):
    rnd = random.Random(seed); lead = 8000; tail = 24000
    total = lead + len(speech) + tail
    noise = (pink if kind == "pink" else white)(total, rnd) if kind != "none" else [0.0] * total
    voiced = [abs(x) for x in speech if abs(x) > 330]
    speech_rms = rms([float(x) for x in speech if abs(x) > 330]) if voiced else rms([float(x) for x in speech])
    if kind != "none":
        k = speech_rms / (10 ** (snr_db / 20.0)) / max(1e-9, rms(noise)); noise = [x * k for x in noise]
    out = array.array("h")
    for i in range(total):
        s = speech[i - lead] if lead <= i < lead + len(speech) else 0
        out.append(max(-32768, min(32767, int(round(s + noise[i])))))
    return out

if __name__ == "__main__":
    src, dst = sys.argv[1], sys.argv[2]
    for name, kind, snr in (("clean", "none", 0), ("pink10", "pink", 10), ("pink5", "pink", 5), ("white10", "white", 10)):
        os.makedirs(os.path.join(dst, name), exist_ok=True)
        for f in sorted(os.listdir(src)):
            if f.lower().endswith(".wav"):
                write(os.path.join(dst, name, f), mix(read(os.path.join(src, f)), kind, snr, seed=hash(f) % 1000 + 7 if False else sum(map(ord, f)) + snr))
        print(name, "gotowe")
