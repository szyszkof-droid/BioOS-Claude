#!/usr/bin/env python3
"""Check selected observations from the Kotlin probes. Supply a run.sh tmp directory or packaged logs."""
import re,sys
from pathlib import Path
p=Path(sys.argv[1])
def read(k):
 f=p/k
 return (f if f.is_file() else f.with_suffix('.txt')).read_text().splitlines()
checks=[]
def verify(label,ok,expect):
 checks.append(bool(ok))
 print(('PASS' if ok else 'FAIL'),label,'—',expect)
rows={x.split()[0]:x for x in read('cooking')+read('pipeline') if x.strip() and x.startswith(('NI','NG'))}
for k in ['NI03','NI04','NI05','NI15','NI21']:
 verify(k,'guard [' in rows[k] and 'guard []' not in rows[k],'ostrzeżenie o zmianie wartości w kroku')
for k in ['NI08','NI20']:
 verify(k,'guard [] | against source []' in rows[k],'poprawny wymiar bez alarmu')
for k in ['NI23','NI24','NI25','NI26','NI29']:
 verify(k,'marker=true' in rows[k] and 'ingredients=[]' not in rows[k] and 'stepLines=[]' not in rows[k],'zachowaj listę oraz kroki')
for k in ['NI50','NI51']:
 verify(k,'approved=[false]' in rows[k] and 'warnings=[Krok' in rows[k] and 'original=123' in rows[k],'ostrzeżenie, oryginał i brak zatwierdzenia po imporcie lub ponownym otwarciu')
for k in ['NI52','NI53']:
 verify(k,'warnings=[' in rows[k] and 'warnings=[]' not in rows[k],'ostrzeżenie w formularzu')
for n in range(54,58):
 k='NI'+str(n)
 verify(k,'half=250.0g 300 kcal' in rows[k],'połowa dwóch porcji po 250 g to 250 g i 300 kcal dla tego produktu')
for k,g in [('NI58',140),('NI59',175),('NI60',18),('NI61',22.5),('NI63',70)]:
 verify(k,('form grams=['+str(g)+']') in rows[k] or 'form grams=[]' in rows[k],f'{g} g lub pytanie o gramy')
for k,m in [('NG01',1425000),('NG02',5400000),('NG03',150000),('NG04',4500000),('NG07',5400000)]:
 verify(k,f'ms=[{m}]' in rows[k],f'czas {m} ms')
for k,m in [('NG21',2.5),('NG23',80.0),('NG27',30.0),('NG30',150.0)]:
 verify(k,f'minutes={m})' in rows[k] and f'hint={m} ' in rows[k],f'głos i przycisk po {m} min')
verify('NG34','ok=false' in rows['NG34'] and 'ms=[]' in rows['NG34'],'brak timera powyżej doby')
for j,v in enumerate([x for x in read('confirm') if x.startswith('Q banan 200 g')][:3]):
 verify('ND01/2-'+str(j),'dbKcal=664' in v and 'allDbReady=true' in v,'664 kcal niezależnie od interpunkcji')
for j,v in enumerate([x for x in read('edits') if x.startswith(' after=')][:4]):
 verify('NK08/9-'+str(j),'after=2 ' in v and 'grams=200.0' in v and 'cooked=400.0' in v,'dwie porcje po zmniejszeniu')
for prefix in ['M0','M1','M3','M4']:
 test=[v for v in read('plus') if v.startswith(prefix+' ')]
 verify('NK20-'+prefix,len(test)==2 and all('Mleko 3,2%, 206.0' in v for v in test),'mleko 3,2% w obu kolejnościach katalogu')
print('TOTAL',len(checks),'PASS',sum(checks),'FAIL',checks.count(False))
sys.exit(int(not all(checks)))
