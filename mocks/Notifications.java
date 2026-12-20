package cfp;

import static cfp.Data.*;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "app", havingValue = "mocks")
class Notifications {
  final Store store;
  final Events events;

  Notifications(Store store, Events events) {
    this.store = store;
    this.events = events;
  }

  @RabbitListener(queues = "notifications")
  @Transactional
  public void consume(String raw) {
    var msg = parse(raw);
    if (!events.receive("notifications", msg)) return;
    var p = msg.get("payload");
    store.db.update(
        "insert into delivery(id,recipient,kind,proposal) values(?,?,?,?) on conflict do nothing",
        id(msg, "messageId"),
        id(p, "recipientId"),
        msg.get("type").asText(),
        id(p, "proposalId"));
  }

  @Scheduled(fixedDelay = 2000)
  @Transactional
  public void deliver() {
    var ok = store.db.queryForObject("select mail from settings", Boolean.class);
    for (var d :
        store.rows(
            "select to_jsonb(d) from delivery d where not delivered and (attempts<5 or ?) for"
                + " update skip locked",
            ok)) {
      store.db.update("insert into attempt(message,success) values(?,?)", id(d, "id"), ok);
      store.db.update(
          "update delivery set attempts=attempts+1,delivered=? where id=? and recipient=?",
          ok,
          id(d, "id"),
          id(d, "recipient"));
    }
  }
}
