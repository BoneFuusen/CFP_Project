"""Параллельные запросы к одному каталогу через настоящий Gateway."""
from client import *
from datetime import datetime, timedelta, timezone
import secrets

for n in (31,32):
    tokens[n]=api(0,'auth/register',dict(name='Тест кэша',email=str(uuid.uuid4())+'@example.invalid',password=secrets.token_urlsafe()),expect=201)['token']
assert not api(31,'auth/me?compact=true')['people']
path='conferences/catalog'
api(0,path,expect=401)
def fetch(n,etag=None):
    headers={'Authorization':'Bearer '+tokens[n]}
    if etag:headers['If-None-Match']=etag
    try:
        response=http.urlopen(http.Request(base+path,headers=headers),timeout=15)
    except urllib.error.HTTPError as error:
        response=error
    with response:
        return response.code,response.headers,response.read()

now=datetime.now(timezone.utc)
edition=api(31,'conferences',dict(name='Параллельное чтение',description='Тест',venue='Онлайн',zone='Asia/Omsk',starts=(now+timedelta(days=7)).isoformat(),deadline=(now+timedelta(days=2)).isoformat(),capacity=1,price=0),expect=201)['id']
with ThreadPoolExecutor(16) as pool:
    batch=list(pool.map(fetch,[31,32]*32))
assert all(code==200 for code,_,_ in batch)
counts=[headers['X-Conference-Cache'] for _,headers,_ in batch]
assert counts.count('MISS')==1 and counts.count('HIT')==63,counts
assert len({body for _,_,body in batch})==1
_,headers,body=batch[0]
assert 'private' in headers['Cache-Control'] and 'Authorization' in headers['Vary']
def places(body):
    doc=json.loads(body)
    assert set(doc)=={'events'}
    return next(c['free'] for c in doc['events'] if c['id']==edition)
assert places(body)==1
tag=headers['ETag']
code,_,body=fetch(32,tag)
assert code==304 and body==b'',(code,body[:100])
print('Каталог: 64 запроса, 1 MISS, 63 HIT, повтор с ETag — 304')
ticket=api(32,'conferences/'+edition+'/book',{},expect=201)
code,h,body=fetch(31,tag)
assert code==200 and h['ETag']!=tag and places(body)==0
assert not api(31,'conferences?section=tickets')['tickets']
assert api(32,'conferences?section=tickets')['tickets'][0]['id']==ticket['id']
assert 'tickets' not in api(32,'conferences?section=inbox')
api(32,'conferences/tickets/'+ticket['id']+'/cancel',{})
assert places(fetch(31)[2])==1
api(31,'auth/logout',{})
assert fetch(31,tag)[0]==401
print('Сброс при бронировании и отмене, изоляция билетов, отзыв сеанса OK')
