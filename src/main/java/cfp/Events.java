package cfp;

import static cfp.Data.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class Events {
  final Store store;
  final RabbitTemplate rabbit;

  Events(Store store, RabbitTemplate rabbit) {
    this.store = store;
    this.rabbit = rabbit;
  }

  static final String EX = "cfp.events";
  static final Map<String, String> bindings =
      Map.of(
          "submission",
              "DecisionReservationRequested DecisionReservationCancelled DecisionRecorded",
          "review",
              "ProposalSubmitted ProposalVersionChanged ProposalWithdrawn"
                  + " DecisionReservationGranted DecisionReservationRejected SpeakerDeclined"
                  + " ParticipationConfirmed",
          "program", "ParticipationConfirmed SpeakerDeclined",
          "notifications",
              "RevisionRequested RevisionResolved ReviewerAssigned ConflictDeclared ReviewerRecused"
                  + " QuorumReached DecisionRecorded ParticipationConfirmed SpeakerDeclined");

  @Bean
  static Declarables topology() {
    List<Declarable> declarations = new ArrayList<>();
    var exchange = new TopicExchange(EX);
    declarations.add(exchange);
    bindings.forEach(
        (name, types) -> {
          var q =
              QueueBuilder.durable(name)
                  .deadLetterExchange("")
                  .deadLetterRoutingKey(name + ".dlq")
                  .build();
          declarations.add(q);
          declarations.add(QueueBuilder.durable(name + ".dlq").build());
          for (var type : types.split(" "))
            declarations.add(BindingBuilder.bind(q).to(exchange).with(type));
        });
    return new Declarables(declarations);
  }

  void emit(String type, long revision, ObjectNode payload) {
    var msg =
        obj(
            "messageId",
            UUID.randomUUID(),
            "type",
            type,
            "schemaVersion",
            1,
            "occurredAt",
            Instant.now(),
            "correlationId",
            payload.path("operationId").asText(payload.path("proposalId").asText()),
            "aggregateId",
            payload.get("proposalId"),
            "aggregateVersion",
            revision,
            "payload",
            payload);
    store.db.update("insert into outbox(body) values (?::jsonb)", msg.toString());
  }

  boolean receive(String consumer, ObjectNode msg) {
    check(
        msg.path("schemaVersion").asInt() == 1
            && Arrays.asList(bindings.get(consumer).split(" ")).contains(msg.path("type").asText()),
        400,
        "Неизвестное событие");
    if (store.db.update(
            "insert into inbox values(?,?) on conflict do nothing", consumer, id(msg, "messageId"))
        == 0) return false;
    store.db.update(
        "insert into audit(actor,action,correlation) values(?,?,?)",
        consumer,
        msg.path("type").asText(),
        msg.path("correlationId").asText());
    return true;
  }

  @Scheduled(fixedDelayString = "${outbox.interval:350}")
  public void publish() {
    for (var row :
        store.rows("select to_jsonb(o) from outbox o where sent_at is null order by id limit 40")) {
      var msg = row.get("body");
      var cd = new CorrelationData(msg.path("messageId").asText());
      try {
        rabbit.convertAndSend(
            EX,
            msg.path("type").asText(),
            msg.toString(),
            m -> {
              m.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
              return m;
            },
            cd);
        if (!cd.getFuture().get(5, TimeUnit.SECONDS).isAck() || cd.getReturned() != null)
          throw new IllegalStateException();
        store.db.update("update outbox set sent_at=now() where id=?", row.get("id").asLong());
      } catch (Exception e) {
        org.slf4j.LoggerFactory.getLogger(Events.class)
            .warn("Повтор публикации {} ({})", cd.getId(), e.getClass().getSimpleName());
        return;
      }
    }
  }
}
