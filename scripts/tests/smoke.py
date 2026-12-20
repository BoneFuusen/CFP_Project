from client import *
import secrets
assert b'id="root"' in http.urlopen(base.split('/api')[0]).read()
if api(0,'auth/config')['demo']:
    assert api(10,'auth/me')['id']==uid(10)
else:
    api(0,'auth/demo',{'userId':uid(1)},expect=403)
    tokens[10]=api(0,'auth/register',{'name':'Проверка Gateway','email':str(uuid.uuid4())+'@example.invalid','password':secrets.token_urlsafe()},expect=201)['token']
assert api(10,'catalog/editions')['items']
items=api(10,s+query)['items']
c=items[0] if items else api(10,s,ed,expect=201)
p=s+'/'+c['id']
update(10,p,'draft',{'title':'Проверка Gateway'})
assert api(10,p)['content']['title']=='Проверка Gateway'
api(10,'auth/logout',{})
api(10,p,expect=401)
print('Smoke OK')
