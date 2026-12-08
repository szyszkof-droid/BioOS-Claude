"""STT (Gemini, najtanszy model audio) dla fraz tools/edits-eval: wav -> transcripts.tsv. Klucz tylko z pliku poza repo."""
import json, base64, urllib.request, csv, io
EV = 'C:/Gry/BioOS-eval/edits-eval/'
key = open('C:/Gry/BioOS-eval/live-spike/key.txt').read().strip()
rows = list(csv.DictReader(open('C:/Gry/BioOS/tools/edits-eval/phrases.tsv', encoding='utf-8'), delimiter='\t'))
out = open(EV + 'transcripts.tsv', 'w', encoding='utf-8'); out.write('id\ttext\n'); cost = 0.0
for r in rows:
    wav = open(EV + 'wav/' + r['id'] + '.wav', 'rb').read()
    body = {'contents': [{'role': 'user', 'parts': [{'text': 'Przepisz tę wypowiedź po polsku, słowo w słowo. Zwróć wyłącznie tekst wypowiedzi, bez komentarzy; jeśli nie ma mowy, zwróć pusty tekst. Możliwe nazwy własne: Piątnica, Deco Moreno, Bakoma, Mlekovita, Łaciate.'}, {'inlineData': {'mimeType': 'audio/wav', 'data': base64.b64encode(wav).decode()}}]}], 'generationConfig': {'temperature': 0, 'thinkingConfig': {'thinkingLevel': 'minimal'}}}
    req = urllib.request.Request('https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-lite:generateContent', json.dumps(body).encode(), {'x-goog-api-key': key, 'Content-Type': 'application/json'})
    d = json.load(urllib.request.urlopen(req, timeout=60)); u = d.get('usageMetadata', {}); cost += u.get('promptTokenCount', 0) * 0.5e-6 + (u.get('candidatesTokenCount', 0) + u.get('thoughtsTokenCount', 0)) * 1.5e-6
    t = ''.join(p.get('text', '') for p in d['candidates'][0]['content']['parts']).strip().replace('\n', ' ').replace('\t', ' ')
    out.write(r['id'] + '\t' + t + '\n')
print('koszt USD %.5f' % cost)
