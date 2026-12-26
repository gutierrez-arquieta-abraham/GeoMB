import re,sys,json
src=open(sys.argv[1],encoding='utf-8').read()
src=re.sub(r'<!--.*?-->','',src,flags=re.S)
out=[]
for m in re.finditer(r'<(string|string-array|plurals) name="([^"]+)"([^>]*)>(.*?)</\1>',src,re.S):
    t,name,attrs,body=m.groups()
    if 'translatable="false"' in attrs: continue
    if t=='string': out.append((name,body))
    elif t=='string-array':
        for i,it in enumerate(re.findall(r'<item>(.*?)</item>',body,re.S)): out.append((f'{name}[{i}]',it))
    else:
        for q,it in re.findall(r'<item quantity="(\w+)">(.*?)</item>',body,re.S): out.append((f'{name}{{{q}}}',it))
json.dump(out,open(sys.argv[2],'w',encoding='utf-8'),ensure_ascii=False,indent=0)
print(len(out), sum(len(v) for _,v in out), sum('\n' in v for _,v in out))
