import re,sys,json,glob,os
S=os.path.dirname(os.path.abspath(__file__))
RES=os.path.join(os.path.dirname(os.path.dirname(S)),'app','src','main','res')
LANGS=['fr','pt','de','it','ja','ko','zh']
DIRS={'fr':'values-fr','pt':'values-pt','de':'values-de','it':'values-it','ja':'values-ja','ko':'values-ko','zh':'values-b+zh+Hans'}
es=dict(json.load(open(f'{S}/es.json',encoding='utf-8')))
tr={l:{} for l in LANGS}
errs=[]
for f in sorted(glob.glob(f'{S}/t*.tsv')):
    for n,line in enumerate(open(f,encoding='utf-8'),1):
        line=line.rstrip('\n')
        if not line.strip(): continue
        p=line.split('\t')
        if len(p)!=8: errs.append(f'{os.path.basename(f)}:{n} columnas={len(p)} {p[0]}'); continue
        if p[0] not in es: errs.append(f'{os.path.basename(f)}:{n} clave desconocida {p[0]}'); continue
        for l,v in zip(LANGS,p[1:]): tr[l][p[0]]=v
PH=re.compile(r'%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[sdfxc%]')
def ph(s): return sorted(PH.findall(s.replace('%%','')))
for k,src in es.items():
    for l in LANGS:
        v=tr[l].get(k)
        if v is None: continue
        if ph(v)!=ph(src): errs.append(f'{l} {k}: huecos {ph(v)} != {ph(src)}')
        if v.count('\\n')!=src.count('\\n'): errs.append(f'AVISO {l} {k}: saltos {v.count(chr(92)+"n")} != {src.count(chr(92)+"n")}')
def esc(v):
    v=re.sub(r"(?<!\\)'",r"\\'",v)
    v=re.sub(r'(?<!\\)"',r'\\"',v)
    v=re.sub(r'&(?!amp;|lt;|gt;|quot;|apos;|#)','&amp;',v)
    if v[:1] in '@?': v='\\'+v
    return v
falt={l:[k for k in es if k not in tr[l] and not k.startswith('app_name')] for l in LANGS}
if '--estado' in sys.argv:
    print('\n'.join(errs) or 'sin errores'); print({l:len(tr[l]) for l in LANGS}, 'de', len(es)); sys.exit()
src=open(f'{RES}/values/strings.xml',encoding='utf-8').read()
src_nc=re.sub(r'<!--.*?-->','',src,flags=re.S)
for l in LANGS:
    t=tr[l]; out=['<?xml version="1.0" encoding="utf-8"?>','<!-- Traducción generada con IA desde el español (dic-2026). Revisar con hablantes nativos. Los textos que faltan aquí salen en español. -->','<resources>']
    for m in re.finditer(r'<(string|string-array|plurals) name="([^"]+)"([^>]*)>(.*?)</\1>',src_nc,re.S):
        typ,name,attrs,body=m.groups()
        if 'translatable="false"' in attrs: continue
        fmt=' formatted="false"' if 'formatted="false"' in attrs else ''
        if typ=='string':
            if name in t: out.append(f'    <string name="{name}"{fmt}>{esc(t[name])}</string>')
        elif typ=='string-array':
            items=re.findall(r'<item>(.*?)</item>',body,re.S)
            keys=[f'{name}[{i}]' for i in range(len(items))]
            if any(k in t for k in keys):
                out.append(f'    <string-array name="{name}">')
                for k,it in zip(keys,items): out.append(f'        <item>{esc(t[k]) if k in t else it}</item>')
                out.append('    </string-array>')
        else:
            its=re.findall(r'<item quantity="(\w+)">(.*?)</item>',body,re.S)
            keys=[f'{name}{{{q}}}' for q,_ in its]
            if any(k in t for k in keys):
                out.append(f'    <plurals name="{name}">')
                for (q,it),k in zip(its,keys): out.append(f'        <item quantity="{q}">{esc(t[k]) if k in t else it}</item>')
                out.append('    </plurals>')
    out.append('</resources>')
    os.makedirs(f'{RES}/{DIRS[l]}',exist_ok=True)
    open(f'{RES}/{DIRS[l]}/strings.xml','w',encoding='utf-8').write('\n'.join(out)+'\n')
print('\n'.join(e for e in errs) or 'sin errores'); print('faltan:',{l:len(v) for l,v in falt.items()})
