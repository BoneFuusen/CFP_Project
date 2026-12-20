"""Копирует одно исправимое сообщение из DLQ. Исходная копия остаётся в очереди."""
import base64
import json
import sys
import urllib.request
import uuid

def call(path, data):
    request = urllib.request.Request(
        "http://rabbit:15672/api/" + path, json.dumps(data).encode(),
        {"Authorization": "Basic " + base64.b64encode(b"local:local").decode(),
         "Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(request, timeout=15))

queue, message_id = sys.argv[1:]
if queue not in ("notifications", "program", "submission", "review"):
    raise SystemExit("Неизвестная очередь")
message_id = str(uuid.UUID(message_id))
rows = call("queues/%2F/" + queue + ".dlq/get", {
    "count": 100, "encoding": "auto", "ackmode": "ack_requeue_true"})
for row in rows:
    try:
        event = json.loads(row["payload"])
    except ValueError:
        continue
    if not isinstance(event, dict) or event.get("messageId") != message_id:
        continue
    response = call("exchanges/%2F/amq.default/publish", {
        "routing_key": queue, "payload_encoding": "string", "payload": row["payload"],
        "properties": {"content_type": "text/plain", "delivery_mode": 2}})
    if not response["routed"]:
        raise SystemExit("Сообщение не маршрутизировано")
    print("Передано получателю", queue, message_id)
    break
else:
    raise SystemExit("Сообщение не найдено среди первых 100")
