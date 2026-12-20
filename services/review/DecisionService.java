package cfp;

import static cfp.Data.*;

import com.fasterxml.jackson.databind.node.*;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(name = "app", havingValue = "review")
class DecisionService {
  final Store store;
  final ReviewService service;
  final ReviewRepository repo;
  final Events events;

  DecisionService(Store store, ReviewService service, ReviewRepository repo, Events events) {
    this.store = store;
    this.service = service;
    this.repo = repo;
    this.events = events;
  }

  void request(ObjectNode op, long revision) {
    events.emit(
        "DecisionReservationRequested",
        revision,
        obj(
            "proposalId",
            op.get("proposalId"),
            "operationId",
            op.get("id"),
            "version",
            op.get("version")));
  }

  ObjectNode begin(ObjectNode c, ObjectNode body) {
    state(
        !c.has("pending")
            && "SUBMITTED".equals(c.path("status").asText())
            && c.get("version").equals(body.get("version")));
    var basis = service.basis(c);
    check(basis.size() >= QuorumService.MIN, 409, "Недостаточно действующих оценок");
    var outcome = required(body, "outcome");
    check(Set.of("ACCEPTED", "REJECTED").contains(outcome), 400, "Выберите итог");
    var op =
        repo.insert(
            "operation",
            id(c, "id"),
            obj(
                "status",
                "PENDING",
                "chairId",
                me(),
                "basis",
                basis,
                "version",
                c.get("version"),
                "outcome",
                outcome,
                "publicFeedback",
                required(body, "publicFeedback")));
    c.set("pending", op.get("id"));
    c.set("operationId", op.get("id"));
    repo.save(c);
    request(op, c.get("aggregateVersion").asLong());
    return obj(
        "operationId",
        op.get("id"),
        "status",
        "PENDING",
        "aggregateVersion",
        c.get("aggregateVersion"));
  }

  void reply(ObjectNode p, boolean granted) {
    var pid = id(p, "proposalId");
    var c = repo.card(pid, true);
    if (!c.has("pending") || !c.get("pending").equals(p.get("operationId"))) return;
    var op = repo.child("operation", id(p, "operationId"));
    if (!op.path("status").asText().equals("PENDING")
        || !op.get("version").equals(p.get("version"))) return;
    if (!granted) {
      repo.update("operation", op.put("status", "FAILED").put("reason", p.path("reason").asText()));
      c.remove("pending");
    } else if (!c.get("version").equals(op.get("version"))
        || !op.get("basis").equals(json.valueToTree(service.basis(c)))) {
      service.cancel(c, "Основание решения изменилось");
    } else {
      c.remove("pending");
      c.put("status", op.get("outcome").asText());
      c.set("publicFeedback", op.get("publicFeedback"));
      repo.update("operation", op.put("status", "COMPLETED"));
      repo.insert("decision", pid, op.deepCopy().put("operationId", op.get("id").asText()));
      events.emit(
          "DecisionRecorded",
          c.get("aggregateVersion").asLong() + 1,
          obj(
              "proposalId",
              pid,
              "operationId",
              op.get("id"),
              "version",
              c.get("version"),
              "outcome",
              op.get("outcome"),
              "publicFeedback",
              op.get("publicFeedback"),
              "recipientId",
              c.get("ownerId")));
    }
    repo.save(c);
  }

  @Scheduled(fixedDelay = 15000)
  @Transactional
  public void reconcile() {
    for (var op :
        store.rows(
            "select data from operation where data->>'status'='PENDING' and updated<now()-interval"
                + " '30 seconds' for update skip locked")) {
      request(
          op,
          store
              .one("select card from proposal_projection where id=?", id(op, "proposalId"))
              .get("aggregateVersion")
              .asLong());
      repo.update("operation", op);
    }
  }
}
