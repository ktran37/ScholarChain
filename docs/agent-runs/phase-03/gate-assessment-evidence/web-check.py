import urllib.request, hashlib, json, datetime
checks = [
 ('config-pom','https://repo.maven.apache.org/maven2/com/typesafe/config/1.4.9/config-1.4.9.pom', 'GET', 100000),
 ('openalex-license','https://openalex.s3.amazonaws.com/LICENSE.txt','GET',20000),
 ('openalex-manifest','https://openalex.s3.amazonaws.com/data/jsonl/manifest.json','GET',1500000),
 ('orcid-release','https://api.figshare.com/v2/articles/34697766','GET',100000),
 ('dblp-release','https://drops.dagstuhl.de/storage/artifacts/dblp/xml/2026/dblp-2026-11-01.xml.gz','HEAD',0),
 ('dblp-md5','https://drops.dagstuhl.de/storage/artifacts/dblp/xml/2026/dblp-2026-11-01.xml.gz.md5','GET',1000),
]
out=[]
for name,url,method,cap in checks:
 r={'name':name,'url':url,'method':method,'checked_at_utc':datetime.datetime.now(datetime.timezone.utc).isoformat()}
 try:
  with urllib.request.urlopen(urllib.request.Request(url,method=method),timeout=25) as response:
   b=response.read(cap+1) if method!='HEAD' else b''
   if len(b)>cap: raise ValueError('response exceeds cap')
   r.update(status=response.status,bytes=len(b),headers={k:v for k,v in response.headers.items() if k.lower() in ['content-length','last-modified','etag']})
   if method!='HEAD': r['sha256']=hashlib.sha256(b).hexdigest()
   if name=='orcid-release':
    d=json.loads(b); r['observed']={k:d.get(k) for k in ['title','published_date','modified_date','size','license','version']}; r['files']=[{k:f.get(k) for k in ['name','size','computed_md5','supplied_md5']} for f in d['files']]
   elif name=='openalex-manifest':
    d=json.loads(b); r['observed']={k:d.get(k) for k in ['date','format','meta']}
   elif name in ['dblp-md5','config-pom']: r['body']=b.decode()
 except Exception as e: r['error']=str(e)
 out.append(r)
print(json.dumps(out,indent=2))
