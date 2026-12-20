from client import *
with ThreadPoolExecutor(2) as pool:
    pair=list(pool.map(lambda _:api(1,s,ed,expect=[201,409]),range(2)))
draft,=[x for x in pair if 'id' in x]
p=s+'/'+draft['id']
for n in [2,6]:
    api(n,p,expect=403)
    assert draft['id'] not in str(api(n,s+query))
api(1,p+'/draft',{'title':'Сохранено'},1)
assert api(1,p)['content']['title']=='Сохранено'
print('T01 OK')
assert 'abstract' in api(1,p+'/submit',{},2,400)['fields']
api(1,p+'/draft',{},1,412)
api(1,p+'/draft',content,2)
api(9,'demo',{'catalog':False})
try:
    api(1,p+'/submit',{},3,503)
    api(1,p+'/draft',content,3)
finally:api(9,'demo',{'catalog':True})
with ThreadPoolExecutor(2) as pool:
    a,b=pool.map(lambda _:api(1,p+'/submit',{},4,key='same'),range(2))
assert a==b and api(1,p+'/versions')['total']==1
api(1,p+'/submit',content,4,409,'same')
api(1,p+'/versions',dict(content,authorIds=[uid(1)]),5,409)
print('T02 T03 OK')
late=s+'/'+uid(202)
text=dict(content,authorIds=[uid(2)])
update(2,late,'versions',text,409)
for result in ['REJECT','APPROVE']:
    c=update(2,late,'revision-requests',{'proposedContent':text,'baseVersion':1,'reason':'Данные'})
    resp=api(8,'submission/revision-requests/'+c['requestId']+'/resolve',{'result':result},rev(c))
    assert resp['version']==(1 if result=='REJECT' else 2)
print('T04 Submission OK')
api(1,'demo',expect=403)
api(1,'demo',{'mail':False},expect=403)
api(6,'submission/proposals',ed,expect=403)
api(1,'catalog/editions/'+uid(101),expect=200)
