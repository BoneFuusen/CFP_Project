package cfp;

import static cfp.Data.*;

import com.fasterxml.jackson.databind.node.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@Transactional
@RequestMapping("/api/v1/review")
@ConditionalOnProperty(name = "app", havingValue = "review")
class ReviewController {
  final ReviewRepository repo;
  final ReviewService service;
  final Store store;
  final Rights rights;

  ReviewController(ReviewRepository repo, ReviewService service, Store store, Rights rights) {
    this.repo = repo;
    this.service = service;
    this.store = store;
    this.rights = rights;
  }

  @GetMapping({"/proposals", "/assignments"})
  Object list(
      HttpServletRequest request,
      @RequestParam(required = false) UUID editionId,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "") String status,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    if (editionId != null)
      allow(rights.has(me(), editionId, "chair") || rights.has(me(), editionId, "reviewer"));
    boolean assignments = request.getRequestURI().endsWith("assignments");
    var result = new ArrayList<ObjectNode>();
    for (var c :
        store.rows(
            "select card from proposal_projection where (cast(? as uuid) is null or"
                + " card->>'editionId'=?) order by id",
            editionId,
            String.valueOf(editionId))) {
      if (service.author(c) || (!service.chair(c) && !service.assigned(c))) continue;
      if (!c.path("content").path("title").asText().toLowerCase().contains(q.toLowerCase()))
        continue;
      var dto = service.view(c);
      if (assignments) {
        for (var a : dto.path("assignments"))
          if (status.isEmpty() || status.equals(a.path("status").asText()))
            result.add(
                ((ObjectNode) a)
                    .put("aggregateVersion", c.get("aggregateVersion").asLong())
                    .put("version", c.get("version").asInt()));
      } else {
        if (status.isEmpty() && c.path("status").asText().equals("WITHDRAWN")) continue;
        if (status.isEmpty()
            || status.equals(c.get("status").asText())
            || dto.path("assignments")
                .valueStream()
                .anyMatch(a -> a.path("status").asText().equals(status))) result.add(dto);
      }
    }
    return page(result, page, size);
  }

  @GetMapping("/proposals/{id}")
  Object card(@PathVariable UUID id) {
    var dto = service.view(repo.card(id, false));
    return ResponseEntity.ok().eTag(dto.get("aggregateVersion").asText()).body(dto);
  }

  @GetMapping("/reviewers")
  Object candidates(
      @RequestParam UUID editionId,
      @RequestParam UUID proposalId,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    var c = repo.card(proposalId, false);
    service.access(c, "assignments", null);
    allow(editionId.equals(id(c, "editionId")));
    return page(
        rights.findByEditionAndAuthority(editionId, "reviewer").stream()
            .map(p -> p.subject)
            .sorted()
            .filter(user -> service.eligible(c, user))
            .map(u -> obj("id", u))
            .toList(),
        page,
        size);
  }

  @GetMapping("/proposals/{pid}/{action:questions|reviews|comments}")
  Object read(
      @PathVariable UUID pid,
      @PathVariable String action,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    var c = repo.card(pid, false);
    service.access(c, action + "-read", null);
    var result =
        switch (action) {
          case "reviews" ->
              repo.children("review", pid).stream()
                  .filter(r -> service.chair(c) || me().equals(id(r, "reviewerId")))
                  .toList();
          case "comments" -> repo.children("internal_comment", pid);
          default -> {
            var questions = repo.children("question", pid);
            var answers = repo.children("answer", pid);
            for (var question : questions)
              for (var answer : answers)
                if (answer.get("questionId").equals(question.get("id")))
                  question.set("answer", answer.get("text"));
            yield questions;
          }
        };
    return page(result, page, size).put("aggregateVersion", c.get("aggregateVersion").asLong());
  }

  @PostMapping({
    "/proposals/{id}/{action:assignments|questions|comments}",
    "/assignments/{id}/{action:reviews|coi|recuse}",
    "/conflicts/{id}/{action:acknowledge}",
    "/questions/{id}/{action:answer}"
  })
  Object change(
      HttpServletRequest req,
      @PathVariable UUID id,
      @PathVariable String action,
      @Valid @RequestBody ObjectNode body) {
    String table =
        switch (action) {
          case "reviews", "coi", "recuse" -> "assignment";
          case "answer" -> "question";
          case "acknowledge" -> "conflict";
          default -> "";
        };
    var pid = table.isEmpty() ? id : id(repo.child(table, id), "proposalId");
    var card = repo.card(pid, true);
    var child = table.isEmpty() ? null : repo.child(table, id);
    return store.command(
        req,
        body,
        200,
        () -> service.access(card, action, child),
        () -> {
          Store.match(req, card);
          return service.change(card, action, child, body);
        });
  }
}
