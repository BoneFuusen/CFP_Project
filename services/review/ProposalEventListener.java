package cfp;

import static cfp.Data.*;

import com.fasterxml.jackson.databind.node.*;
import java.util.*;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "app", havingValue = "review")
class ProposalEventListener {
  final DecisionService decisions;
  final Events events;
  final Store store;
  final ReviewRepository repo;
  final ReviewService service;

  ProposalEventListener(
      DecisionService decisions,
      Events events,
      Store store,
      ReviewRepository repo,
      ReviewService service) {
    this.decisions = decisions;
    this.events = events;
    this.store = store;
    this.repo = repo;
    this.service = service;
  }

  @RabbitListener(queues = "review")
  @Transactional
  public void receive(String raw) {
    var msg = parse(raw);
    if (!events.receive("review", msg)) return;
    var p = (ObjectNode) msg.get("payload");
    UUID pid = id(p, "proposalId");
    store.lock(pid.toString());
    String type = msg.get("type").asText();
    if (type.startsWith("Decision")) {
      decisions.reply(p, type.endsWith("Granted"));
      return;
    }
    long source = msg.path("aggregateVersion").asLong();
    var rows = store.rows("select card from proposal_projection where id=? for update", pid);
    var c = rows.isEmpty() ? obj("id", pid) : rows.getFirst();
    if (c.path("sourceVersion").asLong() >= source) return;
    if (c.has("pending")) service.cancel(c, "Заявка изменилась");
    String status =
        switch (type) {
          case "ProposalWithdrawn" -> "WITHDRAWN";
          case "SpeakerDeclined" -> "DECLINED";
          case "ParticipationConfirmed" -> "CONFIRMED";
          default -> "SUBMITTED";
        };
    if (status.equals("WITHDRAWN"))
      for (var a : repo.children("assignment", pid))
        if (a.get("status").asText().equals("ACTIVE"))
          repo.update("assignment", a.put("status", "CLOSED"));
    c.put("sourceVersion", source).put("status", status);
    c.setAll(
        obj(
            "version",
            p.get("version"),
            "editionId",
            p.get("editionId"),
            "ownerId",
            p.get("ownerId"),
            "content",
            p.get("snapshot")));
    repo.save(c);
  }
}
