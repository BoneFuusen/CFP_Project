package cfp;

import static cfp.Data.*;

import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/catalog/editions")
@ConditionalOnProperty(name = "app", havingValue = "mocks")
class Catalog {
  final JdbcTemplate db;
  final Rights rights;

  Catalog(JdbcTemplate db, Rights rights) {
    this.db = db;
    this.rights = rights;
  }

  @GetMapping
  Object list(
      @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
    return page(
        rights.findBySubject(me()).stream()
            .map(Permission::getEdition)
            .distinct()
            .sorted()
            .map(this::edition)
            .toList(),
        page,
        size);
  }

  @GetMapping("/{id}")
  Object edition(@PathVariable UUID id) {
    allow(rights.findBySubject(me()).stream().anyMatch(p -> p.edition.equals(id)));
    check(
        me().equals(uid(9)) || db.queryForObject("select catalog from settings", Boolean.class),
        503,
        "Каталог временно недоступен");
    return db.queryForObject(
        "select * from catalog where id=?",
        (rs, i) ->
            obj(
                "id",
                id,
                "name",
                rs.getString("name"),
                "zone",
                rs.getString("zone"),
                "published",
                true,
                "deadline",
                rs.getTimestamp("deadline").toInstant(),
                "formats",
                obj("TALK", List.of(30, 45), "WORKSHOP", List.of(60)),
                "criteria",
                List.of("relevance", "depth", "clarity"),
                "quorum",
                2),
        id);
  }
}
