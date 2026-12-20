from client import *
pid=api(1,s+query)['items'][0]['id']
p=r+'/'+pid
card=s+'/'+pid
decision={'version':1,'outcome':'ACCEPTED','publicFeedback':'Участвуйте'}
update(6,p,'decision',decision,409)
a=update(6,p,'assignments',{'reviewerId':uid(5)})
score={'scores':{'relevance':3,'depth':4,'clarity':5},'version':1,'justification':'Обоснование'}
api(5,'review/assignments/'+a['id']+'/reviews',score,rev(api(5,p)))
api(9,'demo',{'mail':False})
v=rev(api(6,p))
op=api(6,p+'/decision',decision,v,202,'decision')
assert api(6,p+'/decision',decision,v,202,'decision')==op
def completed():
    status=api(6,'review/operations/'+op['operationId'])
    assert status['status'] in ['PENDING','COMPLETED'],status
    return status['status']=='COMPLETED'
until(completed,'решение Review')
until(lambda:api(1,card)['status']=='ACCEPTED','решение Submission')
print('T06 решение OK')
def slot():return [x for x in api(9,'demo')['slots'] if x['proposalId']==pid]
assert not slot()
v=rev(api(1,card))
for _ in range(2):api(1,card+'/confirm',{},v,key='confirm')
until(lambda:len(slot())==1,'слот')
update(1,card,'decline')
until(lambda:not slot(),'освобождение слота')
def mail(done):return [x for x in api(9,'demo')['deliveries'] if x['proposal']==pid and x['kind']=='DecisionRecorded' and x['attempts']>0 and x['delivered']==done]
until(lambda:mail(False),'симуляция сбоя')
api(9,'demo',{'mail':True})
until(lambda:len(mail(True))==1,'восстановление почты')
print('T08 T10 T11 участие и почта OK')
