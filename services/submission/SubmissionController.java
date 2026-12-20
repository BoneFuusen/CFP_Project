package cfp;

import static cfp.Data.*;

import com.fasterxml.jackson.databind.node.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@org.springframework.transaction.annotation.Transactional
@RestController
@RequestMapping("/api/v1/submission")
@ConditionalOnProperty(name = "app", havingValue = "submission")
class SubmissionController {
  final Store store;
  final SubmissionService service;
  final SubmissionRepository repo;
  final Rights rights;

  SubmissionController(
      Store store, SubmissionService service, SubmissionRepository repo, Rights rights) {
    this.store = store;
    this.service = service;
    this.repo = repo;
    this.rights = rights;
  }

  boolean owns(ObjectNode c) {
    return me().equals(id(c, "ownerId")) && rights.has(me(), id(c, "editionId"), "speaker");
  }

  ObjectNode read(UUID id) {
    var c = repo.get(id, false);
    allow(
        owns(c)
            || (!c.path("status").asText().equals("DRAFT")
                && rights.has(me(), id(c, "editionId"), "chair")));
    return c;
  }

  @GetMapping({"/proposals", "/revision-requests"})
  Object list(
      HttpServletRequest req,
      @RequestParam(required = false) Boolean archive,
      @RequestParam(required = false) UUID editionId,
      @RequestParam(defaultValue = "") String status,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    if (editionId != null)
      allow(rights.has(me(), editionId, "speaker") || rights.has(me(), editionId, "chair"));
    boolean revisions = req.getRequestURI().endsWith("revision-requests");
    var list =
        store.rows(
            (revisions
                    ? "select"
                          + " data||jsonb_build_object('aggregateVersion',card->'aggregateVersion','currentContent',card->'content')"
                          + " from proposal p join revision_request r on p.id=r.proposal"
                    : "select card from proposal p")
                + " where exists(select 1 from permission where subject=? and"
                + " edition=(card->>'editionId')::uuid and ((authority='speaker' and"
                + " card->>'ownerId'=?) or (authority='chair' and card->>'status'<>'DRAFT'))) and"
                + " (cast(? as uuid) is null or card->>'editionId'=?) order by p.id"
                + (revisions ? ",r.id" : ""),
            me(),
            me().toString(),
            editionId,
            String.valueOf(editionId));
    return page(
        list.stream()
            .filter(
                c ->
                    archive == null
                        || revisions
                        || archive
                            == Set.of("WITHDRAWN", "DECLINED", "REJECTED")
                                .contains(c.path("status").asText()))
            .filter(c -> status.isEmpty() || status.equals(c.path("status").asText()))
            .filter(
                c ->
                    c.path("content")
                        .path("title")
                        .asText()
                        .toLowerCase()
                        .contains(q.toLowerCase()))
            .toList(),
        page,
        size);
  }

  @GetMapping("/proposals/{id}")
  ResponseEntity<?> get(@PathVariable UUID id) {
    var c = read(id);
    var actions = new ArrayList<String>();
    if (owns(c) && !c.has("reservation"))
      switch (c.get("status").asText()) {
        case "DRAFT" -> actions.addAll(List.of("draft", "submit"));
        case "SUBMITTED" -> {
          actions.add("withdraw");
          if (!c.has("requestId")) actions.addAll(List.of("versions", "revision-requests"));
        }
        case "ACCEPTED" -> actions.addAll(List.of("confirm", "decline"));
        case "CONFIRMED" -> actions.add("decline");
      }
    c.set("actions", json.valueToTree(actions));
    return ResponseEntity.ok().eTag(c.get("aggregateVersion").asText()).body(c);
  }

  @GetMapping("/proposals/{id}/versions")
  Object versions(
      @PathVariable UUID id,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    read(id);
    return page(repo.history(id), page, size);
  }

  record CreateDraft(@jakarta.validation.constraints.NotNull UUID editionId) {}

  @PostMapping("/proposals")
  Object create(@Valid @RequestBody CreateDraft draft, HttpServletRequest req) {
    UUID ed = draft.editionId();
    var body = obj("editionId", ed);
    return store.command(
        req,
        body,
        201,
        () -> rights.require(ed, "speaker"),
        () -> service.create(ed, req.getHeader("Authorization")));
  }

  @PutMapping("/proposals/{id}/draft")
  Object draft(@PathVariable UUID id, @Valid @RequestBody ObjectNode body, HttpServletRequest req) {
    return change(id, "draft", body, req);
  }

  @PostMapping(
      "/proposals/{id}/{action:submit|withdraw|versions|revision-requests|confirm|decline}")
  Object change(
      @PathVariable UUID id,
      @PathVariable String action,
      @Valid @RequestBody ObjectNode body,
      HttpServletRequest req) {
    return store.command(
        req,
        body,
        200,
        () -> allow(owns(repo.get(id, true))),
        () -> {
          var c = repo.get(id, true);
          Store.match(req, c);
          return service.change(c, action, body, req.getHeader("Authorization"));
        });
  }

  @PostMapping("/revision-requests/{id}/resolve")
  Object resolve(
      @PathVariable UUID id, @Valid @RequestBody ObjectNode body, HttpServletRequest req) {
    var pid = id(store.one("select data from revision_request where id=?", id), "proposalId");
    return store.command(
        req,
        body,
        200,
        () -> rights.require(id(repo.get(pid, true), "editionId"), "chair"),
        () -> {
          var c = repo.get(pid, true);
          Store.match(req, c);
          return service.resolve(c, id, body);
        });
  }
}
