package cfp;

import static cfp.Data.*;

import com.fasterxml.jackson.databind.node.*;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

class QuorumService {
  static final int MIN = 2;

  static List<UUID> basis(ObjectNode card, List<ObjectNode> assignments, List<ObjectNode> reviews) {
    Map<UUID, UUID> active = new HashMap<>(), latest = new TreeMap<>();
    for (var a : assignments)
      if ("ACTIVE".equals(a.path("status").asText())) active.put(id(a, "id"), id(a, "reviewerId"));
    for (var r : reviews) {
      var reviewer = active.get(id(r, "assignmentId"));
      if (reviewer != null && r.get("version").equals(card.get("version")))
        latest.put(reviewer, id(r, "id"));
    }
    return List.copyOf(latest.values());
  }
}

@Service
@ConditionalOnProperty(name = "app", havingValue = "review")
class ReviewService {
  final ReviewRepository repo;
  final Rights rights;
  final Events events;

  ReviewService(ReviewRepository repo, Rights rights, Events events) {
    this.repo = repo;
    this.rights = rights;
    this.events = events;
  }

  List<UUID> basis(ObjectNode card) {
    var pid = id(card, "id");
    return QuorumService.basis(
        card, repo.children("assignment", pid), repo.children("review", pid));
  }

  boolean chair(ObjectNode c) {
    return rights.has(me(), id(c, "editionId"), "chair");
  }

  boolean author(ObjectNode c) {
    return c.path("content")
        .path("authorIds")
        .valueStream()
        .anyMatch(a -> a.asText().equals(me().toString()));
  }

  boolean eligible(ObjectNode c, UUID user) {
    var pid = id(c, "id");
    return (Boolean.parseBoolean(System.getenv("DEMO"))
            || !user.toString().startsWith("00000000-0000-0000-0000-"))
        && rights.has(user, id(c, "editionId"), "reviewer")
        && !repo.active(pid, user)
        && c.path("content")
            .path("authorIds")
            .valueStream()
            .noneMatch(n -> n.asText().equals(user.toString()))
        && repo.children("conflict", pid).stream().noneMatch(v -> id(v, "reviewerId").equals(user));
  }

  boolean assigned(ObjectNode c) {
    return rights.has(me(), id(c, "editionId"), "reviewer")
        && repo.children("assignment", id(c, "id")).stream()
            .anyMatch(a -> me().equals(id(a, "reviewerId")));
  }

  void access(ObjectNode c, String action, ObjectNode child) {
    var ed = id(c, "editionId");
    boolean owner = me().equals(id(c, "ownerId")) && rights.has(me(), ed, "speaker");
    boolean pc = chair(c) && !author(c);
    boolean reviewer = assigned(c) && !author(c);
    allow(
        switch (action) {
          case "questions-read" -> owner || pc || reviewer && repo.active(id(c, "id"), me());
          case "answer" -> owner;
          case "read", "reviews-read" -> pc || reviewer;
          case "comments", "comments-read", "questions" ->
              pc || reviewer && repo.active(id(c, "id"), me());
          case "reviews", "coi", "recuse" -> reviewer && id(child, "reviewerId").equals(me());
          default -> pc;
        });
  }

  ObjectNode view(ObjectNode c) {
    access(c, "read", null);
    var pid = id(c, "id");
    var dto = c.deepCopy();
    if (chair(c)) {
      dto.put("count", basis(c).size()).put("quorum", QuorumService.MIN);
      dto.set("conflicts", json.valueToTree(repo.children("conflict", pid)));
    } else {
      dto.remove(List.of("operationId", "publicFeedback"));
    }
    dto.set(
        "assignments",
        json.valueToTree(
            repo.children("assignment", pid).stream()
                .filter(a -> chair(c) || me().equals(id(a, "reviewerId")))
                .toList()));
    return dto;
  }

  void notify(ObjectNode c, String type, UUID recipient, ObjectNode extra) {
    events.emit(
        type,
        c.get("aggregateVersion").asLong() + 1,
        obj(
                "proposalId",
                c.get("id"),
                "version",
                c.get("version"),
                "editionId",
                c.get("editionId"),
                "recipientId",
                recipient)
            .setAll(extra));
  }

  ObjectNode change(ObjectNode c, String action, ObjectNode child, ObjectNode b) {
    UUID pid = id(c, "id"), ed = id(c, "editionId");
    state("SUBMITTED".equals(c.path("status").asText()));
    if (c.has("pending")) state(action.equals("coi") || action.equals("recuse"));
    var before = basis(c);
    ObjectNode result;
    switch (action) {
      case "assignments" -> {
        UUID reviewer = id(b, "reviewerId");
        check(
            eligible(c, reviewer),
            409,
            "Авторство, конфликт интересов или недопустимое назначение");
        result = repo.insert("assignment", pid, obj("reviewerId", reviewer, "status", "ACTIVE"));
        notify(c, "ReviewerAssigned", reviewer, obj("assignmentId", result.get("id")));
      }
      case "coi", "recuse" -> {
        state("ACTIVE".equals(child.path("status").asText()));
        boolean coi = action.equals("coi");
        result =
            child
                .put("status", coi ? "COI" : "RECUSED")
                .put("reason", coi ? required(b, "reason") : b.path("reason").asText(""));
        repo.update("assignment", result);
        if (coi)
          repo.insert(
              "conflict",
              pid,
              obj(
                  "assignmentId",
                  child.get("id"),
                  "reviewerId",
                  me(),
                  "reason",
                  child.get("reason"),
                  "acknowledged",
                  false));
        notify(
            c,
            coi ? "ConflictDeclared" : "ReviewerRecused",
            rights.chair(ed),
            obj("assignmentId", child.get("id")));
        if (c.has("pending")) cancel(c, "Назначение прекращено");
      }
      case "acknowledge" -> {
        state(!child.path("acknowledged").asBoolean());
        result = child.put("acknowledged", true);
        repo.update("conflict", result);
      }
      case "reviews" -> {
        state(
            "ACTIVE".equals(child.path("status").asText())
                && c.get("version").equals(b.get("version")));
        var scores = b.path("scores");
        check(scores.size() == 3, 400, "Заполните три критерия");
        for (var k : List.of("relevance", "depth", "clarity")) {
          var s = scores.path(k);
          check(s.isInt() && s.asInt() >= 1 && s.asInt() <= 5, 400, "Допустимы оценки от 1 до 5");
        }
        result =
            repo.insert(
                "review",
                pid,
                obj(
                    "reviewerId",
                    me(),
                    "assignmentId",
                    child.get("id"),
                    "version",
                    c.get("version"),
                    "scores",
                    scores,
                    "justification",
                    required(b, "justification")));
      }
      case "questions" -> result = repo.insert("question", pid, obj("text", required(b, "text")));
      case "answer" ->
          result =
              repo.insert(
                  "answer", pid, obj("text", required(b, "text"), "questionId", child.get("id")));
      case "comments" ->
          result =
              repo.insert(
                  "internal_comment", pid, obj("authorId", me(), "text", required(b, "text")));
      default -> throw new Problem(404, "Команда не найдена", obj());
    }
    if (before.size() < QuorumService.MIN && basis(c).size() >= QuorumService.MIN)
      notify(c, "QuorumReached", rights.chair(ed), obj());
    repo.save(c);
    result.set("aggregateVersion", c.get("aggregateVersion"));
    return result;
  }

  void cancel(ObjectNode c, String reason) {
    var op = repo.child("operation", id(c, "pending"));
    repo.update("operation", op.put("status", "CANCELLED").put("reason", reason));
    c.remove("pending");
    events.emit(
        "DecisionReservationCancelled",
        c.get("aggregateVersion").asLong() + 1,
        obj("proposalId", c.get("id"), "operationId", op.get("id"), "version", op.get("version")));
  }
}
