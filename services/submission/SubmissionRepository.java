package cfp;

import static cfp.Data.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app", havingValue = "submission")
class SubmissionRepository {
  final Store store;

  SubmissionRepository(Store store) {
    this.store = store;
  }

  ObjectNode get(UUID id, boolean lock) {
    return store.one("select card from proposal where id=?" + (lock ? " for update" : ""), id);
  }

  void save(ObjectNode card) {
    store.db.update(
        "update proposal set card=?::jsonb where id=?", card.toString(), id(card, "id"));
  }

  void insert(ObjectNode card) {
    store.db.update("insert into proposal values(?,?::jsonb)", id(card, "id"), card.toString());
  }

  void snapshot(ObjectNode card) {
    store.db.update(
        "insert into proposal_version(proposal,version,snapshot) values(?,?,?::jsonb)",
        id(card, "id"),
        card.path("version").asInt(),
        card.get("content").toString());
  }

  List<ObjectNode> history(UUID id) {
    return store.rows(
        "select jsonb_build_object('version',version,'content',snapshot,'created',created) from"
            + " proposal_version where proposal=? order by version desc",
        id);
  }
}
