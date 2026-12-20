from client import *
pid=api(1,s+query)['items'][0]['id']
p=r+'/'+pid
until(lambda:any(c['id']==pid for c in api(6,r+query)['items']),'проекция')
def assign(n,code=200):return update(6,p,'assignments',{'reviewerId':uid(n)},code)
def act(n,a,action,body,code=200):return api(n,'review/assignments/'+a['id']+'/'+action,body,rev(api(n,p)),code)
score={'scores':{'relevance':3,'depth':4,'clarity':5},'version':1,'justification':'Обоснование'}
assign(1,409)
assign(7,409)
a=assign(3)
act(3,a,'reviews',score)
act(3,a,'coi',{'reason':'Моя компания'})
act(3,a,'reviews',score,409)
assign(3,409)
assert api(6,p)['count']==0
a=assign(4)
act(4,a,'reviews',score)
act(4,a,'recuse',{})
assert api(6,p)['count']==0
print('T05 OK')
a=assign(4)
act(4,a,'reviews',score)
act(4,a,'reviews',score)
assert api(6,p)['count']==1
print('T06 повтор OK')
update(6,p,'comments',{'text':'Секрет'})
question=update(6,p,'questions',{'text':'Вопрос'})
questions=api(1,p+'/questions')
assert 'Секрет' not in str(questions) and 'reviewerId' not in str(questions)
api(1,'review/questions/'+question['id']+'/answer',{'text':'Ответ'},rev(questions))
for suffix in ['','/reviews','/comments']:api(1,p+suffix,expect=403)
api(8,r+query,expect=403)
tokens[99]='invalid'
api(99,p,expect=401)
print('T07 OK')
api(7,p+'/reviews',expect=403)
api(1,'review/assignments/'+a['id']+'/reviews',score,rev(api(6,p)),403)
