import json, os, time, urllib.request as http, urllib.error, uuid
from concurrent.futures import ThreadPoolExecutor
base=os.getenv('BASE','http://127.0.0.1:18080')+'/api/v1/'
def uid(n):return '00000000-0000-0000-0000-%012d'%n
tokens={}
def api(n,path,data=None,v=None,expect=200,key=None,method=None):
    if n and n not in tokens:tokens[n]=api(0,'auth/demo',{'userId':uid(n)})['token']
    headers={'Content-Type':'application/json','Idempotency-Key':key or str(uuid.uuid4())}
    if n:headers['Authorization']='Bearer '+tokens[n]
    if v is not None:headers['If-Match']='"%s"'%v
    try:
        r=http.urlopen(http.Request(base+path,None if data is None else json.dumps(data).encode(),headers,method=method or ('PUT' if path.endswith('/draft') else None)),timeout=10)
    except urllib.error.HTTPError as e:r=e
    raw=r.read()
    assert r.code in (expect if type(expect)==list else [expect]),(n,path,r.code,raw[:500],expect)
    return json.loads(raw)
def until(fn,desc,timeout=35):
    end=time.monotonic()+timeout
    while time.monotonic()<end:
        result=fn()
        if result:return result
        time.sleep(.25)
    raise AssertionError('Тайм-аут '+desc)
s='submission/proposals'
r='review/proposals'
ed={'editionId':uid(101)}
query='?editionId='+uid(101)
content={'title':'Доставка событий','audience':'ПК','abstract':'Описание','format':'TALK','durationMinutes':30,'authorIds':[uid(1),uid(7)]}
def rev(c):return c['aggregateVersion']
def update(n,path,action,body={},expect=200):return api(n,path+'/'+action,body,rev(api(n,path)),expect)
