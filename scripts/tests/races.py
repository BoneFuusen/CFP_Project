from client import *
import base64,sys
def publish(kind,pid,op,version=1,revision=1):
    msg={'messageId':str(uuid.uuid4()),'type':kind,'aggregateVersion':revision,'aggregateId':pid,'schemaVersion':1,'correlationId':op,'occurredAt':'2026-01-01T00:00:00Z','payload':{'operationId':op,'proposalId':pid,'version':version,'editionId':uid(101),'ownerId':uid(1),'speakerIds':[uid(1)],'recipientId':uid(1),'snapshot':content}}
    body={'properties':{'content_type':'text/plain','delivery_mode':2},'routing_key':kind,'payload_encoding':'string','payload':json.dumps(msg)}
    req=http.Request('http://rabbit:15672/api/exchanges/%2F/cfp.events/publish',json.dumps(body).encode(),{'Authorization':'Basic '+base64.b64encode(b'local:local').decode(),'Content-Type':'application/json'})
    assert json.load(http.urlopen(req))['routed']
def prepare(n,pid,version=1,chair=6):
    path=r+'/'+pid
    until(lambda:api(chair,path,expect=[200,404]).get('version')==version,'версия')
    for reviewer in (3,4):
        a=update(chair,path,'assignments',{'reviewerId':uid(reviewer)})
        api(reviewer,'review/assignments/'+a['id']+'/reviews',{'scores':dict(clarity=5,relevance=4,depth=4),'version':version,'justification':'Хорошо'},rev(api(reviewer,path)))
    assert api(chair,path)['count']==2
def new():
    c=api(1,s,ed,expect=201)
    pid=c['id']
    update(1,s+'/'+pid,'submit',content)
    prepare(1,pid)
    return pid
def decide(pid,outcome='REJECTED'):
    return update(6,r+'/'+pid,'decision',{'outcome':outcome,'version':1,'publicFeedback':'Доработать'},202)['operationId']
def result(op):return api(6,'review/operations/'+op)['status']
def active():return next(c['id'] for c in api(1,s+query)['items'] if c['status']=='SUBMITTED')
phase=sys.argv[1]
if phase=='setup':
    old=next(c['id'] for c in api(1,s+query)['items'] if c['status']=='DECLINED')
    publish('ParticipationConfirmed',old,str(uuid.uuid4()))
    prepare(2,uid(202),2,8)
    late=s+'/'+uid(202)
    request=update(2,late,'revision-requests',dict(baseVersion=2,proposedContent=dict(content,authorIds=[uid(2)]),reason='Ещё одна правка'))
    api(8,'submission/revision-requests/'+request['requestId']+'/resolve',dict(result='APPROVE'),rev(request))
    until(lambda:api(8,r+'/'+uid(202))['version']==3,'новая версия')
    assert api(8,r+'/'+uid(202))['count']==0
    pid=new()
    path=s+'/'+pid
    cancelled,grant=str(uuid.uuid4()),str(uuid.uuid4())
    publish('DecisionReservationCancelled',pid,cancelled)
    publish('DecisionReservationRequested',pid,cancelled)
    publish('DecisionReservationRequested',pid,grant)
    until(lambda:api(1,path).get('reservation')==grant,'отмена до запроса и резерв')
    update(1,path,'withdraw',{},409)
    update(1,path,'versions',content,409)
    publish('DecisionReservationCancelled',pid,grant)
    until(lambda:'reservation' not in api(1,path),'снятие резерва')
    assert not api(9,'demo')['slots']
    print('T04 T09 T10 OK')
if phase=='offline':
    pid=active()
    op=decide(pid)
    assert result(op)=='PENDING'
    update(1,s+'/'+pid,'withdraw')
    assert api(1,s+'/'+pid)['status']=='WITHDRAWN'
    print('T09 отзыв первым')
if phase=='online':
    pid=next(c['id'] for c in api(1,s+query)['items'] if c['status']=='WITHDRAWN')
    path=r+'/'+pid
    until(lambda:api(6,path)['status']=='WITHDRAWN','доставка отзыва')
    c=api(6,path)
    assert all(a['status']=='CLOSED' for a in c['assignments'])
    assert result(c['operationId']) in ('FAILED','CANCELLED')
    assert len([x for x in api(6,r+query+'&status=WITHDRAWN')['items'] if x['id']==pid])==1
    pid=new()
    op=decide(pid)
    until(lambda:api(1,s+'/'+pid)['status']=='REJECTED','отклонение')
    publish('DecisionReservationGranted',pid,op)
    publish('DecisionReservationGranted',pid,op)
    update(1,s+'/'+pid,'confirm',{},409)
    assert result(op)=='COMPLETED'
    new()
    print('T08 T09 T11 OK')
if phase=='cancel':
    pid=active()
    op=decide(pid)
    c=api(3,r+'/'+pid)
    api(3,'review/assignments/'+c['assignments'][0]['id']+'/coi',{'reason':'Конфликт'},rev(c))
    assert result(op)=='CANCELLED'
if phase=='restart':
    pid=active()
    until(lambda:'reservation' not in api(1,s+'/'+pid),'отмена резерва')
    c=api(6,r+'/'+pid)
    assert result(c['operationId'])=='CANCELLED' and c['count']==1
    assert not api(9,'demo')['slots']
    assert len([x for x in api(9,'demo')['deliveries'] if x['kind']=='DecisionRecorded' and x['proposal']!=pid])==2
    print('T09 восстановление OK')
