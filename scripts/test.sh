#!/bin/sh
. "$(dirname "$0")/isolated.sh"
run_api submission.py
run_api review.py
run_api decision.py
run_api races.py setup
stack stop rabbit
run_api races.py offline
stack exec -T submissiondb psql -U postgres -d cfp -Atc "select count(*) from outbox where sent_at is null" | grep -E '^[1-9]'
stack up -d --wait rabbit
run_api races.py online
stack stop rabbit
run_api races.py cancel
stack up -d --wait rabbit
stack restart submission review mocks
stack up -d --wait
run_api races.py restart
run_api - <<'PY'
import base64, json, urllib.request
data = {"messageId":"00000000-0000-0000-0000-000000000931", "type":"SpeakerDeclined", "schemaVersion":1, "aggregateVersion":8, "aggregateId":"00000000-0000-0000-0000-000000000911", "payload":{"proposalId":"00000000-0000-0000-0000-000000000911"}}
body = {"properties":{"content_type":"text/plain","delivery_mode":2}, "routing_key":"program.dlq","payload_encoding":"string","payload":json.dumps(data)}
request = urllib.request.Request("http://rabbit:15672/api/exchanges/%2F/amq.default/publish", json.dumps(body).encode(), {"Authorization":"Basic "+base64.b64encode(b"local:local").decode(),"Content-Type":"application/json"})
assert json.load(urllib.request.urlopen(request,timeout=10))["routed"]
PY
run_api replay.py program 00000000-0000-0000-0000-000000000931
run_api replay.py program 00000000-0000-0000-0000-000000000931
for attempt in 1 2 3 4 5 6 7 8 9 10; do
  count=$(stack exec -T mocksdb psql -U postgres -d cfp -Atc "select count(*) from inbox where consumer='program' and message_id='00000000-0000-0000-0000-000000000931'")
  [ "$count" = 1 ] && break
  sleep 1
done
[ "$count" = 1 ] || { echo 'Нет записи Program после обработки DLQ' >&2; exit 1; }
run_api conferences.py
./scripts/assign-organizer.sh 101 speaker21@example.org
stack exec -T mocksdb psql -U postgres -d cfp -Atc "select count(*) from catalog c join account a on c.organizer=a.id where a.email='speaker21@example.org'" | grep '^2$'
run_api cache.py
