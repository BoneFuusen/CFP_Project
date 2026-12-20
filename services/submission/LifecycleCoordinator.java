package cfp;

import static cfp.Data.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.*;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "app", havingValue = "submission")
class LifecycleCoordinator {
  final Store store;
  final SubmissionRepository repo;
  final Events events;

  LifecycleCoordinator(Store store, SubmissionRepository repo, Events events) {
    this.store = store;
    this.repo = repo;
    this.events = events;
  }

  @RabbitListener(queues = "submission")
  @Transactional
  public void receive(String raw) {
    var msg = parse(raw);
    if (!events.receive("submission", msg)) return;
    var p = (ObjectNode) msg.get("payload");
    var pid = id(p, "proposalId");
    var op = id(p, "operationId");
    var c = repo.get(pid, true);
    var existing =
        store.db.queryForList(
            "select status from lifecycle_operation where id=? and proposal=?",
            String.class,
            op,
            pid);
    String prev = existing.isEmpty() ? "NEW" : existing.getFirst();
    boolean mine = c.path("reservation").asText().equals(op.toString());
    String next;
    switch (msg.path("type").asText()) {
      case "DecisionReservationRequested" -> {
        boolean grant =
            prev.equals("GRANTED") && mine
                || prev.equals("NEW")
                    && !c.has("reservation")
                    && !c.has("requestId")
                    && c.path("status").asText().equals("SUBMITTED")
                    && c.get("version").equals(p.get("version"));
        if (grant && !mine) c.put("reservation", op.toString());
        next = prev.equals("NEW") ? (grant ? "GRANTED" : "REJECTED") : prev;
        events.emit(
            grant ? "DecisionReservationGranted" : "DecisionReservationRejected",
            c.get("aggregateVersion").asLong(),
            p.deepCopy()
                .put("reason", grant ? "" : "Изменились версия, состояние или запрос правки"));
      }
      case "DecisionReservationCancelled" -> {
        if (prev.equals("APPLIED")) return;
        if (mine) c.remove("reservation");
        next = "CANCELLED";
      }
      case "DecisionRecorded" -> {
        if (prev.equals("APPLIED") || prev.equals("CANCELLED")) return;
        state(
            mine
                && prev.equals("GRANTED")
                && c.get("version").equals(p.get("version"))
                && Set.of("ACCEPTED", "REJECTED").contains(p.path("outcome").asText()));
        c.remove("reservation");
        c.put("status", p.get("outcome").asText())
            .put("publicFeedback", p.get("publicFeedback").asText());
        TalkProposal.bump(c);
        store.db.update("insert into decision_projection values(?,?::jsonb)", pid, p.toString());
        next = "APPLIED";
      }
      default -> throw new IllegalArgumentException();
    }
    store.db.update(
        "insert into lifecycle_operation values(?,?,?) on conflict(id) do update set"
            + " status=excluded.status",
        op,
        pid,
        next);
    repo.save(c);
  }
}
