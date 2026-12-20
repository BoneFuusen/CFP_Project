package cfp;

import static cfp.Data.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

/**
 * Identity проверяет активность сеанса. Остальные сервисы обновляют локальные права при смене
 * ревизии.
 */
@Component
class SessionAccess {
  final JdbcTemplate db;
  final TransactionTemplate tx;
  final RestClient identity;

  SessionAccess(JdbcTemplate db, TransactionTemplate tx) {
    this.db = db;
    this.tx = tx;
    var factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(2000);
    factory.setReadTimeout(4000);
    identity = RestClient.builder().requestFactory(factory).baseUrl("http://mocks:8080").build();
  }

  boolean valid(Jwt jwt) {
    if (jwt.getId() == null) return false;
    if ("mocks".equals(System.getenv("APP"))) {
      return Boolean.TRUE.equals(
          db.queryForObject(
              "select exists(select from login_session where id=? and subject=? and"
                  + " expires_at>now() and (not demo or ?))",
              Boolean.class,
              UUID.fromString(jwt.getId()),
              UUID.fromString(jwt.getSubject()),
              Boolean.parseBoolean(System.getenv("DEMO"))));
    }
    var revision = db.queryForObject("select revision from access_version", Long.class);
    ObjectNode state;
    try {
      state =
          identity
              .get()
              .uri("/internal/access?since=" + revision)
              .headers(h -> h.setBearerAuth(jwt.getTokenValue()))
              .retrieve()
              .body(ObjectNode.class);
    } catch (org.springframework.web.client.RestClientException ex) {
      return false;
    }
    if (state == null) return false;
    if (state.has("permissions"))
      tx.executeWithoutResult(
          status -> {
            long current =
                db.queryForObject("select revision from access_version for update", Long.class);
            if (current >= state.path("revision").asLong()) return;
            db.update(
                "delete from permission where subject in (select subject from synced_subject)");
            db.update("delete from synced_subject");
            for (var p : state.get("permissions")) {
              db.update(
                  "insert into permission(subject,edition,authority) values(?,?,?)",
                  id(p, "subject"),
                  id(p, "edition"),
                  p.path("authority").asText());
              db.update(
                  "insert into synced_subject values(?) on conflict do nothing", id(p, "subject"));
            }
            db.update("update access_version set revision=?", state.get("revision").asLong());
          });
    return true;
  }
}
