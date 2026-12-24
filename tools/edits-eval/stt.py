"""STT (Gemini, najtanszy model audio) dla fraz tools/edits-eval: wav -> transcripts.tsv. Klucz tylko z pliku poza repo."""
import json, base64, urllib.request, csv, io
from pathlib import Path
import tempfile
import os

if __name__ != "__main__" or os.getenv("BIOOS_LAB") != "1":
    raise SystemExit("Requires BIOOS_LAB=1")
variant = "gemini"
if variant == "gemini":
    if os.getenv("BIOOS_LAB_NETWORK") != "1":
        raise SystemExit("Requires BIOOS_LAB_NETWORK=1")
    key = os.getenv("GEMINI_API_KEY")
    if not key and os.getenv("BIOOS_LAB_KEY_FILE"):
        key = Path(os.environ["BIOOS_LAB_KEY_FILE"]).read_text(encoding="utf-8-sig").strip()
    if not key:
        raise SystemExit("No key supplied")
if not os.getenv("BIOOS_LAB_INPUT"):
    raise SystemExit("Requires BIOOS_LAB_INPUT")
root = Path(os.environ["BIOOS_LAB_INPUT"])
EV = str(root / "edits-eval") + os.sep
output = os.getenv("BIOOS_LAB_OUTPUT") or None
if output:
    Path(output).mkdir(parents=True, exist_ok=True)
OUT = tempfile.mkdtemp(prefix="edits-eval-", dir=output) + os.sep
print(OUT)
rows = list(csv.DictReader(open(Path(__file__).with_name('phrases.tsv'), encoding='utf-8'), delimiter='\t'))
out = open(OUT + 'transcripts.tsv', 'x', encoding='utf-8'); out.write('id\ttext\n'); cost = 0.0
for r in rows:
    if not r['id'].replace('-', '').replace('_', '').isalnum():
        raise ValueError('Invalid id')
    wav = open(EV + 'wav/' + r['id'] + '.wav', 'rb').read()
    body = {'contents': [{'role': 'user', 'parts': [{'text': 'Przepisz tę wypowiedź po polsku, słowo w słowo. Zwróć wyłącznie tekst wypowiedzi, bez komentarzy; jeśli nie ma mowy, zwróć pusty tekst. Możliwe nazwy własne: Piątnica, Deco Moreno, Bakoma, Mlekovita, Łaciate.'}, {'inlineData': {'mimeType': 'audio/wav', 'data': base64.b64encode(wav).decode()}}]}], 'generationConfig': {'temperature': 0, 'thinkingConfig': {'thinkingLevel': 'minimal'}}}
    req = urllib.request.Request('https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-lite:generateContent', json.dumps(body).encode(), {'x-goog-api-key': key, 'Content-Type': 'application/json'})
    d = json.load(urllib.request.urlopen(req, timeout=60)); u = d.get('usageMetadata', {}); cost += u.get('promptTokenCount', 0) * 0.5e-6 + (u.get('candidatesTokenCount', 0) + u.get('thoughtsTokenCount', 0)) * 1.5e-6
    t = ''.join(p.get('text', '') for p in d['candidates'][0]['content']['parts']).strip().replace('\n', ' ').replace('\t', ' ')
    out.write(r['id'] + '\t' + t + '\n')
print('koszt USD %.5f' % cost)
