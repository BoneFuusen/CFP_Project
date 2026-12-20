package cfp;

import static cfp.Data.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app", havingValue = "review")
class ReviewRepository {
  final Store store;

  ReviewRepository(Store store) {
    this.store = store;
  }

  ObjectNode card(UUID pid, boolean lock) {
    return store.one(
        "select card from proposal_projection where id=?" + (lock ? " for update" : ""), pid);
  }

  void save(ObjectNode c) {
    c.put("aggregateVersion", c.path("aggregateVersion").asLong() + 1);
    store.db.update(
        "insert into proposal_projection values(?,?::jsonb) on conflict(id) do update set"
            + " card=excluded.card",
        id(c, "id"),
        c.toString());
  }

  ObjectNode child(String table, UUID id) {
    return store.one("select data from " + table + " where id=?", id);
  }

  List<ObjectNode> children(String table, UUID pid) {
    return store.rows(
        "select data from "
            + table
            + " where proposal=? order by "
            + (table.equals("review") ? "seq" : "data->>'created',id"),
        pid);
  }

  ObjectNode insert(String table, UUID pid, ObjectNode data) {
    var key = UUID.randomUUID();
    data.put("id", key.toString())
        .put("proposalId", pid.toString())
        .put("created", java.time.Instant.now().toString());
    store.db.update(
        "insert into " + table + "(id,proposal,data) values(?,?,?::jsonb)",
        key,
        pid,
        data.toString());
    return data;
  }

  void update(String table, ObjectNode data) {
    store.db.update(
        "update "
            + table
            + " set data=?::jsonb"
            + (table.equals("operation") ? ",updated=now()" : "")
            + " where id=?",
        data.toString(),
        id(data, "id"));
  }

  boolean active(UUID pid, UUID user) {
    return children("assignment", pid).stream()
        .anyMatch(
            a -> id(a, "reviewerId").equals(user) && a.path("status").asText().equals("ACTIVE"));
  }
}
