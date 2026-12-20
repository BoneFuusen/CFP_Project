package cfp;

import static cfp.Data.*;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "app", havingValue = "mocks")
class Program {
  final ConferenceCache cache;
  final Store store;
  final Events events;

  Program(ConferenceCache cache, Store store, Events events) {
    this.cache = cache;
    this.store = store;
    this.events = events;
  }

  @RabbitListener(queues = "program")
  @Transactional
  public void consume(String raw) {
    var msg = parse(raw);
    if (!events.receive("program", msg)) return;
    var p = msg.get("payload");
    int changed =
        store.db.update(
            "insert into program values (?,?,?,?::jsonb) on conflict(id) do update set"
                + " revision=excluded.revision,active=excluded.active,data=excluded.data where"
                + " program.revision<excluded.revision",
            id(p, "proposalId"),
            msg.get("aggregateVersion").asLong(),
            msg.path("type").asText().equals("ParticipationConfirmed"),
            p.toString());
    if (changed > 0 && p.hasNonNull("editionId")) cache.programChanged(id(p, "editionId"));
  }
}
