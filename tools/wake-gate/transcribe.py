"""Transkrypcja segmentów bramki (tools/wake-gate/criteria.md). Użycie: python -I transcribe.py gemini|vosk
Wejście: C:/Gry/BioOS-eval/wake-gate/segments.tsv; wyjście: transcripts_<wariant>.tsv. Klucz tylko z pliku poza repo; limit kosztu w skrypcie."""
import sys, wave, io, json, time, base64, urllib.request, os
EV = 'C:/Gry/BioOS-eval/wake-gate/'
D3 = 'C:/Gry/BioOS-eval/live-spike/nagrania_uzytkownika_3/'; D2 = 'C:/Gry/BioOS-eval/live-spike/nagrania_uzytkownika_2/'
MODEL = 'gemini-3.1-flash-lite'; P_IN, P_OUT = 0.50 / 1e6, 1.50 / 1e6   # audio wejście / wyjście, USD za token (ze strony cennika, decyzja 73)
LIMIT = 0.25

def base(name): return name.split('#')[0]
def clip(row):
    name, st, kind, a, b = row
    d = D3 if st == '3' else D2
    with wave.open(d + base(name) + '_przetworzony.wav') as w:
        sr = w.getframerate(); w.setpos(int(int(a) * sr / 1000)); n = int((int(b) - int(a)) * sr / 1000); pcm = w.readframes(n)
    return sr, pcm

def wav_bytes(sr, pcm):
    bio = io.BytesIO()
    with wave.open(bio, 'wb') as w: w.setnchannels(1); w.setsampwidth(2); w.setframerate(sr); w.writeframes(pcm)
    return bio.getvalue()

rows = [l.rstrip('\n').split('\t') for l in open(EV + 'segments.tsv', encoding='utf-8')][1:]
rows = [r for r in rows if len(r) == 5]
variant = sys.argv[1]
if variant == 'cut':
    os.makedirs(EV + 'seg', exist_ok=True)
    for r in rows:
        sr, pcm = clip(r)
        open(EV + 'seg/' + r[0].replace('#', '_') + '.wav', 'wb').write(wav_bytes(sr, pcm))
    sys.exit(0)
GRAMMAR = variant == 'vosk-grammar'
out = open(EV + 'transcripts_%s.tsv' % variant, 'w', encoding='utf-8'); out.write('name\tkind\tdur_ms\tstt_ms\tin_tok\tout_tok\ttext\n')
spent = 0.0
if variant == 'gemini':
    key = open('C:/Gry/BioOS-eval/live-spike/key.txt').read().strip()
    hint = ' Możliwe nazwy własne: Piątnica, Deco Moreno, Bakoma, Mlekovita, Łaciate, Coca-Cola.'
    for r in rows:
        assert spent < LIMIT, 'limit kosztu skryptu'
        sr, pcm = clip(r)
        body = {'contents': [{'role': 'user', 'parts': [{'text': 'Przepisz tę wypowiedź po polsku, słowo w słowo. Zwróć wyłącznie tekst wypowiedzi, bez komentarzy; jeśli nie ma mowy, zwróć pusty tekst.' + hint},
                {'inlineData': {'mimeType': 'audio/wav', 'data': base64.b64encode(wav_bytes(sr, pcm)).decode()}}]}], 'generationConfig': {'temperature': 0, 'thinkingConfig': {'thinkingLevel': 'minimal'}}}
        req = urllib.request.Request('https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent' % MODEL, json.dumps(body).encode(), {'x-goog-api-key': key, 'Content-Type': 'application/json'})
        t0 = time.time()
        try: d = json.load(urllib.request.urlopen(req, timeout=60))
        except Exception as e: out.write('%s\t%s\t%d\t-1\t0\t0\tERROR %s\n' % (r[0], r[2], len(pcm) // 32, str(e)[:80])); continue
        ms = int((time.time() - t0) * 1000); u = d.get('usageMetadata', {}); i = u.get('promptTokenCount', 0); o = u.get('candidatesTokenCount', 0) + u.get('thoughtsTokenCount', 0); spent += i * P_IN + o * P_OUT
        ps = d.get('candidates', [{}])[0].get('content', {}).get('parts', []); txt = ''.join(p.get('text', '') for p in ps).strip().replace('\n', ' ').replace('\t', ' ')
        out.write('%s\t%s\t%d\t%d\t%d\t%d\t%s\n' % (r[0], r[2], len(pcm) // 32, ms, i, o, txt)); out.flush()
    print('koszt USD %.4f' % spent)
else:
    from vosk import Model, KaldiRecognizer, SetLogLevel
    SetLogLevel(-1); mdir = EV + '../dane-zrodlowe/vosk/model/'; m = Model(mdir + os.listdir(mdir)[0])
    for r in rows:
        sr, pcm = clip(r); rec = KaldiRecognizer(m, sr, json.dumps(['hej bajo', '[unk]'])) if GRAMMAR else KaldiRecognizer(m, sr); t0 = time.time()
        for i in range(0, len(pcm), 8000): rec.AcceptWaveform(pcm[i:i + 8000])
        txt = json.loads(rec.FinalResult()).get('text', ''); ms = int((time.time() - t0) * 1000)
        out.write('%s\t%s\t%d\t%d\t0\t0\t%s\n' % (r[0], r[2], len(pcm) // 32, ms, txt)); out.flush()
out.close()
