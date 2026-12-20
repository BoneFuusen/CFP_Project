package cfp;

import static cfp.Data.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;

@org.springframework.transaction.annotation.Transactional
@RestController
@RequestMapping("/api/v1/demo")
@ConditionalOnProperty(name = "app", havingValue = "mocks")
class Operator {
  final ConferenceCache cache;
  final Store store;

  Operator(ConferenceCache cache, Store store) {
    this.cache = cache;
    this.store = store;
  }

  void authorize() {
    allow(Boolean.parseBoolean(System.getenv("DEMO")));
    store.rights.require(uid(101), "operator");
  }

  @GetMapping
  Object view() {
    authorize();
    return store
        .one("select to_jsonb(s) from settings s")
        .setAll(
            obj(
                "slots",
                store.rows("select data from program where active order by id"),
                "deliveries",
                store.rows("select to_jsonb(d) from delivery d order by id"),
                "attempts",
                store.rows("select to_jsonb(a) from attempt a order by id desc limit 100"),
                "editions",
                store.rows("select to_jsonb(c) from catalog c order by id")));
  }

  @PostMapping
  Object update(@Valid @RequestBody ObjectNode body, HttpServletRequest req) {
    return store.command(
        req,
        body,
        200,
        this::authorize,
        () -> {
          for (var k : List.of("catalog", "mail"))
            if (body.path(k).isBoolean())
              store.db.update("update settings set " + k + "=?", body.get(k).asBoolean());
          if (body.has("open")) cache.catalogChanged();
          if (body.has("open"))
            store.db.update(
                "update catalog set deadline=now()+case when ? then interval '30 days' else"
                    + " interval '-1 day' end where id=?",
                body.get("open").asBoolean(),
                id(body, "editionId"));
          return obj("saved", true);
        });
  }
}
