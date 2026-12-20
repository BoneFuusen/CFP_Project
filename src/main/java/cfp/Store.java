package cfp;

import static cfp.Data.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class Store {
  final JdbcTemplate db;
  final Rights rights;

  Store(JdbcTemplate db, Rights rights) {
    this.db = db;
    this.rights = rights;
  }

  List<ObjectNode> rows(String sql, Object... args) {
    return db.query(sql, (rs, i) -> parse(rs.getString(1)), args);
  }

  ObjectNode one(String sql, Object... args) {
    var result = rows(sql, args);
    check(!result.isEmpty(), 404, "Запись не найдена");
    return result.getFirst();
  }

  void lock(String key) {
    db.query("select pg_advisory_xact_lock(hashtextextended(?,0))", rs -> {}, key);
  }

  static void match(HttpServletRequest req, ObjectNode card) {
    check(
        ("\"" + card.path("aggregateVersion").asLong() + "\"").equals(req.getHeader("If-Match")),
        412,
        "Карточка изменилась. Обновите данные");
  }

  public ResponseEntity<?> command(
      HttpServletRequest req,
      ObjectNode body,
      int status,
      Runnable authorize,
      Supplier<ObjectNode> change) {
    var key = req.getHeader("Idempotency-Key");
    check(key != null && !key.isBlank() && key.length() <= 128, 400, "Требуется Idempotency-Key");
    String scope = me() + " " + req.getMethod() + " " + req.getRequestURI() + " " + key;
    lock(scope);
    authorize.run();
    String hash;
    try {
      hash =
          HexFormat.of()
              .formatHex(
                  MessageDigest.getInstance("SHA-256")
                      .digest(body.toString().getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
    var seen = rows("select to_jsonb(i) from idempotency_record i where scope=?", scope);
    ObjectNode result;
    if (seen.isEmpty()) {
      result = change.get();
      db.update(
          "insert into idempotency_record values (?,?,?::jsonb)", scope, hash, result.toString());
      db.update(
          "insert into audit(actor,action,correlation) values(?,?,?)",
          me().toString(),
          req.getRequestURI(),
          key);
    } else {
      check(
          hash.equals(seen.getFirst().path("hash").asText()),
          409,
          "Ключ уже использован для другого запроса");
      result = (ObjectNode) seen.getFirst().get("result");
    }
    var response = ResponseEntity.status(status);
    if (status == 202)
      response.header(
          "Location", "/api/v1/review/operations/" + result.path("operationId").asText());
    if (result.has("aggregateVersion")) response.eTag(result.get("aggregateVersion").asText());
    return response.body(result);
  }
}
