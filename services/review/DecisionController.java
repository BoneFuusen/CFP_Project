package cfp;

import static cfp.Data.*;

import com.fasterxml.jackson.databind.node.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@Transactional
@RequestMapping("/api/v1/review")
@ConditionalOnProperty(name = "app", havingValue = "review")
class DecisionController {
  final ReviewRepository repo;
  final ReviewService service;
  final Store store;
  final DecisionService decisions;

  DecisionController(
      ReviewRepository repo, ReviewService service, Store store, DecisionService decisions) {
    this.repo = repo;
    this.service = service;
    this.store = store;
    this.decisions = decisions;
  }

  record RecordDecision(
      @jakarta.validation.constraints.Positive int version,
      @jakarta.validation.constraints.NotBlank String outcome,
      @jakarta.validation.constraints.NotBlank String publicFeedback) {}

  @PostMapping("/proposals/{id}/decision")
  Object begin(
      @PathVariable UUID id, @Valid @RequestBody RecordDecision request, HttpServletRequest req) {
    ObjectNode body = json.valueToTree(request);
    var card = repo.card(id, true);
    return store.command(
        req,
        body,
        202,
        () -> service.access(card, "decision", null),
        () -> {
          Store.match(req, card);
          return decisions.begin(card, body);
        });
  }

  @GetMapping("/operations/{id}")
  Object status(@PathVariable UUID id) {
    var op = repo.child("operation", id);
    service.access(repo.card(id(op, "proposalId"), false), "decision", null);
    return op.put("operationId", id.toString());
  }
}
