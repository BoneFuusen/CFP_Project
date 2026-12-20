package cfp;

import static cfp.Data.*;

import com.fasterxml.jackson.databind.node.*;
import java.time.*;
import java.util.*;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

@Component
@ConditionalOnProperty(name = "app", havingValue = "submission")
class CatalogClient {
  final Clock clock;

  CatalogClient(Clock clock) {
    this.clock = clock;
  }

  ObjectNode load(UUID ed, String auth) {
    try {
      return RestClient.create()
          .get()
          .uri("http://mocks:8080/api/v1/catalog/editions/" + ed)
          .header("Authorization", auth)
          .retrieve()
          .body(ObjectNode.class);
    } catch (Exception ex) {
      throw new Problem(503, "Каталог недоступен. Ввод сохранён в форме", obj());
    }
  }

  boolean open(ObjectNode ed) {
    return ed.path("published").asBoolean()
        && clock.instant().isBefore(Instant.parse(ed.get("deadline").asText()));
  }
}

class TalkProposal {
  static ObjectNode draft(UUID id, UUID owner, UUID ed) {
    return obj(
        "id",
        id,
        "ownerId",
        owner,
        "editionId",
        ed,
        "status",
        "DRAFT",
        "version",
        0,
        "aggregateVersion",
        1,
        "content",
        obj("authorIds", List.of(owner)));
  }

  static void editable(ObjectNode card) {
    check(!card.has("reservation"), 409, "Решение на согласовании");
    state(!card.has("requestId"));
  }

  static ObjectNode content(ObjectNode card, ObjectNode input, ObjectNode ed, Rights rights) {
    var result = obj();
    var errors = obj();
    for (String key : List.of("title", "abstract", "audience", "format")) {
      String value = input.path(key).isTextual() ? input.get(key).asText().strip() : "";
      result.put(key, value);
      if (ed != null && value.isEmpty()) errors.put(key, "Обязательное поле");
    }
    var duration = input.path("durationMinutes");
    if (duration.isInt()) result.set("durationMinutes", duration);
    if (ed != null) {
      var options = ed.path("formats").path(result.path("format").asText());
      if (!options.isArray()) errors.put("format", "Выберите формат");
      if (!duration.isInt() || !options.valueStream().anyMatch(duration::equals))
        errors.put("durationMinutes", "Выберите допустимую длительность");
    }
    var authors = new LinkedHashSet<UUID>();
    authors.add(id(card, "ownerId"));
    if (input.has("authorIds")) {
      check(input.get("authorIds").isArray(), 400, "Укажите список авторов");
      for (var a : input.get("authorIds")) {
        UUID author = UUID.fromString(a.asText());
        check(
            author.equals(id(card, "ownerId"))
                || rights.has(author, id(card, "editionId"), "speaker")
                || rights.has(author, id(card, "editionId"), "reviewer")
                || rights.has(author, id(card, "editionId"), "chair"),
            400,
            "Неизвестный автор");
        authors.add(author);
      }
    }
    result.set("authorIds", json.valueToTree(authors));
    if (card.path("version").asInt() > 0)
      check(
          result.get("authorIds").equals(card.path("content").get("authorIds")),
          409,
          "Авторы зафиксированы при подаче");
    if (!errors.isEmpty()) throw new Problem(400, "Проверьте поля заявки", errors);
    return result;
  }

  static int bump(ObjectNode c) {
    int v = c.path("aggregateVersion").asInt() + 1;
    c.put("aggregateVersion", v);
    return v;
  }

  static ObjectNode payload(ObjectNode c) {
    return obj(
        "proposalId",
        c.get("id"),
        "editionId",
        c.get("editionId"),
        "ownerId",
        c.get("ownerId"),
        "version",
        c.get("version"),
        "authorIds",
        c.path("content").get("authorIds"),
        "snapshot",
        c.get("content"));
  }
}

@Service
@ConditionalOnProperty(name = "app", havingValue = "submission")
class SubmissionService implements ApplicationRunner {
  final SubmissionRepository repo;
  final CatalogClient catalog;
  final Events events;
  final Store store;

  SubmissionService(SubmissionRepository repo, CatalogClient catalog, Events events, Store store) {
    this.repo = repo;
    this.catalog = catalog;
    this.events = events;
    this.store = store;
  }

  @Transactional
  public void run(ApplicationArguments ignored) {
    if (!Boolean.parseBoolean(System.getenv("DEMO"))) return;
    for (int n : List.of(101, 102)) {
      if (!store.rows("select card from proposal where id=?", uid(n + 100)).isEmpty()) continue;
      var card = TalkProposal.draft(uid(n + 100), uid(2), uid(n));
      repo.insert(card);
      TalkProposal.bump(card);
      version(
          card,
          obj(
              "title",
              n == 101 ? "Очереди без потерь" : "Как измерять задержки",
              "abstract",
              "Разберём опыт эксплуатации распределённого сервиса и ошибки при нагрузке.",
              "audience",
              "Разработчики",
              "format",
              "TALK",
              "durationMinutes",
              30,
              "authorIds",
              List.of(uid(2))));
      repo.save(card);
    }
  }

  ObjectNode create(UUID ed, String auth) {
    check(catalog.open(catalog.load(ed, auth)), 409, "Приём закрыт");
    var c = TalkProposal.draft(UUID.randomUUID(), me(), ed);
    repo.insert(c);
    return c;
  }

  void version(ObjectNode c, ObjectNode content) {
    int v = c.path("version").asInt() + 1;
    c.put("version", v).put("status", "SUBMITTED").set("content", content);
    repo.snapshot(c);
    events.emit(
        v == 1 ? "ProposalSubmitted" : "ProposalVersionChanged",
        c.path("aggregateVersion").asLong(),
        TalkProposal.payload(c));
  }

  ObjectNode change(ObjectNode c, String action, ObjectNode body, String auth) {
    String status = c.get("status").asText();
    UUID ed = id(c, "editionId"), proposal = id(c, "id");
    int rev = TalkProposal.bump(c);
    check(!c.has("reservation"), 409, "Решение на согласовании");
    switch (action) {
      case "draft" -> {
        state(status.equals("DRAFT"));
        c.set("content", TalkProposal.content(c, body, null, store.rights));
      }
      case "submit", "versions", "revision-requests" -> {
        state(status.equals(action.equals("submit") ? "DRAFT" : "SUBMITTED"));
        TalkProposal.editable(c);
        var rules = catalog.load(ed, auth);
        boolean late = action.equals("revision-requests");
        check(
            rules.path("published").asBoolean() && catalog.open(rules) != late,
            409,
            late
                ? "Срок ещё не истёк"
                : "Приём закрыт. Для изменения поданной заявки запросите правку");
        var input =
            late
                ? body.path("proposedContent")
                : action.equals("submit") && body.isEmpty() ? c.get("content") : body;
        check(input.isObject(), 400, "Нужно содержание доклада");
        var text = TalkProposal.content(c, (ObjectNode) input, rules, store.rights);
        if (!late) version(c, text);
        else {
          state(c.get("version").equals(body.get("baseVersion")));
          var request = UUID.randomUUID();
          var data =
              obj(
                  "id",
                  request,
                  "proposalId",
                  proposal,
                  "proposedContent",
                  text,
                  "reason",
                  required(body, "reason"),
                  "baseVersion",
                  c.get("version"),
                  "status",
                  "OPEN");
          store.db.update(
              "insert into revision_request values(?,?,?::jsonb)",
              request,
              proposal,
              data.toString());
          c.put("requestId", request.toString());
          events.emit(
              "RevisionRequested",
              rev,
              obj(
                  "proposalId",
                  proposal,
                  "requestId",
                  request,
                  "baseVersion",
                  c.get("version"),
                  "recipientId",
                  store.rights.chair(ed)));
        }
      }
      case "withdraw" -> {
        state(status.equals("SUBMITTED"));
        if (c.has("requestId")) close(c, "WITHDRAWN", "");
        c.put("status", "WITHDRAWN");
        events.emit("ProposalWithdrawn", rev, TalkProposal.payload(c));
      }
      case "confirm", "decline" -> {
        boolean yes = action.equals("confirm");
        state(status.equals("ACCEPTED") || (!yes && status.equals("CONFIRMED")));
        c.put("status", yes ? "CONFIRMED" : "DECLINED");
        store.db.update(
            "insert into participation(proposal,status) values(?,?)",
            proposal,
            c.get("status").asText());
        var payload = TalkProposal.payload(c);
        payload.set("speakerIds", c.path("content").get("authorIds"));
        payload.put("recipientId", (yes ? me() : store.rights.chair(ed)).toString());
        events.emit(yes ? "ParticipationConfirmed" : "SpeakerDeclined", rev, payload);
      }
      default -> throw new Problem(404, "Неизвестная команда", obj());
    }
    repo.save(c);
    return c;
  }

  void close(ObjectNode c, String result, String comment) {
    var request = id(c, "requestId");
    store.db.update(
        "update revision_request set data=data||?::jsonb where id=?",
        obj("status", result, "comment", comment).toString(),
        request);
    events.emit(
        "RevisionResolved",
        c.get("aggregateVersion").asLong(),
        obj(
            "requestId",
            request,
            "proposalId",
            c.get("id"),
            "baseVersion",
            c.get("version"),
            "result",
            result,
            "recipientId",
            c.get("ownerId")));
    c.remove("requestId");
  }

  ObjectNode resolve(ObjectNode c, UUID request, ObjectNode body) {
    state(
        c.path("requestId").asText().equals(request.toString())
            && !c.has("reservation")
            && c.path("status").asText().equals("SUBMITTED"));
    var data = store.one("select data from revision_request where id=?", request);
    state(c.get("version").equals(data.get("baseVersion")));
    var result = required(body, "result");
    check(List.of("APPROVE", "REJECT").contains(result), 400, "Выберите результат");
    TalkProposal.bump(c);
    close(c, result, body.path("comment").asText(""));
    if (result.equals("APPROVE")) version(c, (ObjectNode) data.get("proposedContent"));
    repo.save(c);
    return c;
  }
}
