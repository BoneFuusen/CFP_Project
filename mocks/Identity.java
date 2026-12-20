package cfp;

import static cfp.Data.*;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.*;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.*;
import com.nimbusds.jwt.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
@ConditionalOnProperty(name = "app", havingValue = "mocks")
class Identity {
  final Rights rights;
  final RSAKey key;
  final JdbcTemplate db;
  final boolean demo = Boolean.parseBoolean(System.getenv("DEMO"));
  final Pbkdf2PasswordEncoder passwords = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
  final String dummy = passwords.encode(UUID.randomUUID().toString());

  Identity(Rights rights, JdbcTemplate db) throws Exception {
    this.rights = rights;
    this.db = db;
    var rows = db.queryForList("select data from identity_key", String.class);
    if (rows.isEmpty()) {
      key = new RSAKeyGenerator(2048).keyID(UUID.randomUUID().toString()).generate();
      db.update("insert into identity_key values (?)", key.toJSONString());
    } else key = RSAKey.parse(rows.getFirst());
  }

  @GetMapping("/jwks")
  Object jwks() {
    return new JWKSet(key.toPublicJWK()).toJSONObject();
  }

  record Login(
      @NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(max = 256) String password) {}

  record Register(
      @NotBlank @Size(max = 80) String name,
      @NotBlank @Email @Size(max = 254) String email,
      @NotBlank @Size(min = 12, max = 256) String password) {}

  record Demo(@NotNull UUID userId) {}

  record Entry(UUID id, String hash) {}

  static String normalize(String s) {
    return s.strip().toLowerCase(Locale.ROOT);
  }

  @GetMapping("/config")
  Object config() {
    return obj("demo", demo);
  }

  @PostMapping("/demo")
  @Transactional
  Object demo(@Valid @RequestBody Demo body) throws Exception {
    allow(
        demo
            && java.util.stream.IntStream.rangeClosed(1, 10)
                .anyMatch(n -> uid(n).equals(body.userId())));
    return issue(body.userId(), true);
  }

  @PostMapping("/register")
  @Transactional(rollbackFor = Exception.class)
  @org.springframework.web.bind.annotation.ResponseStatus(
      org.springframework.http.HttpStatus.CREATED)
  Object register(@Valid @RequestBody Register body) throws Exception {
    var user = UUID.randomUUID();
    db.query("select pg_advisory_xact_lock(hashtextextended('account-catalog',0))", rs -> {});
    int inserted =
        db.update(
            "insert into account(id,email,display_name,password_hash) values(?,?,?,?) on"
                + " conflict(email) do nothing",
            user,
            normalize(body.email()),
            body.name().strip(),
            passwords.encode(body.password()));
    check(inserted == 1, 409, "Адрес уже зарегистрирован. Войдите в свой аккаунт");
    db.update(
        "insert into permission(subject,edition,authority) select ?,id,'speaker' from catalog",
        user);
    db.update("insert into audit(actor,action) values(?,'register')", user.toString());
    return issue(user, false);
  }

  @PostMapping("/login")
  @Transactional
  Object login(@Valid @RequestBody Login body) throws Exception {
    var rows =
        db.query(
            "select id,password_hash from account where email=?",
            (rs, i) -> new Entry(rs.getObject(1, UUID.class), rs.getString(2)),
            normalize(body.email()));
    var account = rows.isEmpty() ? new Entry(null, dummy) : rows.getFirst();
    check(
        passwords.matches(body.password(), account.hash()) && account.id() != null,
        401,
        "Неверная почта или пароль");
    return issue(account.id(), false);
  }

  Object issue(UUID user, boolean test) throws Exception {
    var session = UUID.randomUUID();
    var expiry = Instant.now().plusSeconds(43200);
    var jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
            new JWTClaimsSet.Builder()
                .jwtID(session.toString())
                .issuer("cfp")
                .audience("platform")
                .subject(user.toString())
                .expirationTime(Date.from(expiry))
                .build());
    jwt.sign(new RSASSASigner(key));
    db.update(
        "insert into login_session values(?,?,?,?)",
        session,
        user,
        java.sql.Timestamp.from(expiry),
        test);
    db.update("insert into audit(actor,action) values(?,'login')", user.toString());
    return obj("token", jwt.serialize());
  }

  @PostMapping("/logout")
  @Transactional
  Object logout(@AuthenticationPrincipal Jwt token) {
    db.update(
        "delete from login_session where id=? and subject=?", UUID.fromString(token.getId()), me());
    db.update("insert into audit(actor,action) values(?,'logout')", me().toString());
    return obj("signedOut", true);
  }

  @Scheduled(fixedDelay = 3600000)
  public void cleanup() {
    db.update("delete from login_session where expires_at<=now()");
  }

  record Profile(
      @NotBlank @Size(max = 80) String name,
      @NotBlank @Size(max = 256) String password,
      @NotNull @Size(max = 256) String replacement) {}

  @PostMapping("/profile")
  @Transactional
  Object edit(@Valid @RequestBody Profile b, @AuthenticationPrincipal Jwt jwt) {
    var hashes =
        db.queryForList(
            "select password_hash from account where id=? for update", String.class, me());
    allow(!hashes.isEmpty());
    check(passwords.matches(b.password(), hashes.getFirst()), 403, "Неверный текущий пароль");
    boolean change = !b.replacement().isEmpty();
    check(
        !change || (!b.replacement().isBlank() && b.replacement().length() >= 12),
        400,
        "Минимум 12 символов");
    db.update(
        "update account set display_name=?,password_hash=? where id=?",
        b.name().strip(),
        change ? passwords.encode(b.replacement()) : hashes.getFirst(),
        me());
    if (change)
      db.update(
          "delete from login_session where subject=? and id<>?",
          me(),
          UUID.fromString(jwt.getId()));
    db.update("insert into audit(actor,action) values(?,'profile')", me().toString());
    return obj("saved", true);
  }

  @GetMapping("/me")
  Object profile(@RequestParam(defaultValue = "false") boolean compact) {
    var profile =
        obj(
            "id",
            me(),
            "rights",
            rights.findBySubject(me()).stream()
                .map(r -> obj("edition", r.getEdition(), "authority", r.getAuthority()))
                .toList());
    db.query(
        "select display_name,email from account where id=?",
        rs -> {
          profile.put("name", rs.getString(1)).put("email", rs.getString(2));
        },
        me());
    profile.put("demo", demo);
    if (compact && profile.has("email")) {
      profile.putArray("people");
      return profile;
    }
    profile.set(
        "people",
        json.valueToTree(
            db.query(
                "select id,display_name from account order by display_name,id",
                (rs, i) -> obj("id", rs.getObject(1), "name", rs.getString(2)))));
    return profile;
  }
}

@RestController
@ConditionalOnProperty(name = "app", havingValue = "mocks")
class PermissionSync {
  final JdbcTemplate db;

  PermissionSync(JdbcTemplate db) {
    this.db = db;
  }

  @GetMapping("/internal/access")
  @Transactional(
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ,
      readOnly = true)
  Object sync(@RequestParam long since) {
    long rev = db.queryForObject("select revision from access_version", Long.class);
    var result = obj("revision", rev);
    if (since < rev)
      result.set(
          "permissions",
          json.valueToTree(
              db.query(
                  "select subject,edition,authority from permission join account on"
                      + " account.id=permission.subject",
                  (rs, i) ->
                      obj(
                          "subject",
                          rs.getObject(1),
                          "edition",
                          rs.getObject(2),
                          "authority",
                          rs.getString(3)))));
    return result;
  }
}
