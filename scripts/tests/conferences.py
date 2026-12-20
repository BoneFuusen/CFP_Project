from client import *
from datetime import datetime, timedelta, timezone
import secrets
def future(days,minutes=0):return (datetime.now(timezone.utc)+timedelta(days=days,minutes=minutes)).isoformat()
def register(i):
    body=dict(email=f'speaker{i}@example.org',password=secrets.token_urlsafe(),name=f'Участник {i}')
    tokens[i]=api(0,'auth/register',body,expect=201)['token']
    account=api(i,'auth/me')
    assert account['email']==body['email'] and 'password' not in str(account)
    assert all(x['authority']=='speaker' for x in account['rights'])
    return body,account['id']
chair,owner=register(21)
speaker,author=register(22)
api(0,'auth/register',dict(chair,email=chair['email'].upper()),expect=409)
api(0,'auth/register',dict(chair,role='chair'),expect=400)
api(0,'auth/register',dict(chair,password='a'),expect=400)
api(0,'auth/login',dict(email=chair['email'],password='not-the-password'),expect=401)
api(21,'auth/logout',{})
for path in ['auth/me',s,r]:api(21,path,expect=401)
tokens[21]=api(0,'auth/login',dict(email=chair['email'].upper(),password=chair['password']))['token']
assert api(21,'auth/me')['id']==owner
print('Аккаунты и отзыв JWT OK')
start=future(30)
conf=dict(name='Тестовая конференция',description='Системы',venue='Зал',zone='Asia/Omsk',starts=start,deadline=future(20),capacity=1,price=100)
edition=api(21,'conferences',conf,expect=201)['id']
path='conferences/'+edition
api(22,path+'/team',expect=403)
api(22,path+'/reviewers',{'email':speaker['email']},expect=403)
first,irina=register(23)
second,oleg=register(24)
ticket=api(22,path+'/book',{},expect=201,key='ticket')
assert api(22,path+'/book',{},expect=201,key='ticket')==ticket
api(23,path+'/book',{},expect=409)
ticketpath='conferences/tickets/'+ticket['id']
api(23,ticketpath+'/pay',{},expect=403)
assert api(22,ticketpath+'/pay',{})['status']=='ISSUED'
assert api(22,ticketpath+'/cancel',{})['status']=='REFUNDED'
nextid=api(23,path+'/book',{},expect=201)['id']
api(23,'conferences/tickets/'+nextid+'/pay',{})
api(21,'conferences/tickets/'+nextid+'/check-in',{})
assert len(api(21,path+'/team')['attendees'])==1
print('Бронь, оплата, возврат, посещение OK')
for person in [first,second]:
    api(21,path+'/reviewers',{'email':person['email']})
pid=api(22,s,{'editionId':edition},expect=201)['id']
card=s+'/'+pid
update(22,card,'submit',dict(content,authorIds=[author]))
proj=r+'/'+pid
until(lambda:api(21,proj,expect=[200,404]).get('id')==pid,'проекция конференции')
for n,reviewer in [(23,irina),(24,oleg)]:
    a=update(21,proj,'assignments',{'reviewerId':reviewer})
    api(n,'review/assignments/'+a['id']+'/reviews',{'scores':dict(clarity=5,relevance=4,depth=4),'version':1,'justification':'Хорошо'},rev(api(n,proj)))
update(21,proj,'decision',{'outcome':'ACCEPTED','version':1,'publicFeedback':'Принято'},202)
until(lambda:api(22,card)['status']=='ACCEPTED','решение')
update(22,card,'confirm')
program=path+'/program'
until(lambda:api(21,program),'подтверждённый спикер')
assert not api(24,program)
slot=dict(room='A',begins=start,published=True,curator='Имя',material='Готово',rehearsal=future(25))
api(22,program+'/'+pid,slot,expect=403)
api(21,program+'/'+pid,slot)
assert api(22,program)[0]['curator']=='Имя'
assert 'curator' not in api(24,program)[0]
update(22,card,'decline')
until(lambda:not api(24,program),'слот удалён')
print('Отбор, подготовка и публикация программы на новых аккаунтах OK')
