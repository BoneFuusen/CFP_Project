package cfp;

import static cfp.Data.*;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import jakarta.persistence.*;
import jakarta.servlet.http.*;
import java.time.*;
import java.util.*;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.*;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.http.*;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.*;

@SpringBootApplication
@EnableScheduling
@RestController
public class App {
  public static void main(String[] args) {
    SpringApplication.run(App.class, args);
  }

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  @GetMapping("/health")
  Object health() {
    return obj("ready", true);
  }

  @Bean
  SecurityFilterChain security(HttpSecurity h, SessionAccess sessions) throws Exception {
    var decoder = NimbusJwtDecoder.withJwkSetUri("http://mocks:8080/api/v1/auth/jwks").build();
    var base =
        new DelegatingOAuth2TokenValidator<Jwt>(
            JwtValidators.createDefaultWithIssuer("cfp"),
            (Jwt jwt) ->
                jwt.getExpiresAt() != null
                        && jwt.getAudience() != null
                        && jwt.getAudience().contains("platform")
                    ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token")));
    decoder.setJwtValidator(
        jwt -> {
          var result = base.validate(jwt);
          if (result.hasErrors()) return result;
          return sessions.valid(jwt)
              ? result
              : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
        });
    return h.csrf(c -> c.disable())
        .sessionManagement(
            s ->
                s.sessionCreationPolicy(
                    org.springframework.security.config.http.SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            a ->
                a.requestMatchers(
                        "/health",
                        "/api/v1/auth/login",
                        "/api/v1/auth/register",
                        "/api/v1/auth/config",
                        "/api/v1/auth/demo",
                        "/api/v1/auth/jwks")
                    .permitAll()
                    .anyRequest()
                    .authenticated())
        .oauth2ResourceServer(
            o ->
                o.jwt(j -> j.decoder(decoder))
                    .authenticationEntryPoint(
                        (r, res, e) -> {
                          res.setStatus(401);
                          res.setContentType("application/json;charset=UTF-8");
                          res.getWriter().print(error(401, "Требуется вход", obj()).toString());
                        }))
        .build();
  }
}

@Entity
class Permission {
  @Id Long id;
  UUID subject, edition;
  String authority;

  public UUID getEdition() {
    return edition;
  }

  public String getAuthority() {
    return authority;
  }
}

interface Rights extends JpaRepository<Permission, Long> {
  List<Permission> findBySubject(UUID subject);

  List<Permission> findByEditionAndAuthority(UUID edition, String authority);

  boolean existsBySubjectAndEditionAndAuthority(UUID subject, UUID edition, String authority);

  default boolean has(UUID user, UUID ed, String role) {
    return existsBySubjectAndEditionAndAuthority(user, ed, role);
  }

  default void require(UUID ed, String role) {
    allow(has(me(), ed, role));
  }

  default UUID chair(UUID ed) {
    return findByEditionAndAuthority(ed, "chair").stream()
        .map(a -> a.subject)
        .sorted(Comparator.comparing(u -> u.toString().startsWith("00000000-0000-0000-0000-")))
        .findFirst()
        .orElseThrow(() -> new Problem(409, "Назначьте председателя выпуска", obj()));
  }
}

class Data {
  static final ObjectMapper json =
      new ObjectMapper()
          .findAndRegisterModules()
          .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

  static ObjectNode obj(Object... pairs) {
    var n = json.createObjectNode();
    for (int i = 0; i < pairs.length; i += 2)
      n.set((String) pairs[i], json.valueToTree(pairs[i + 1]));
    return n;
  }

  static ObjectNode parse(String s) {
    try {
      return (ObjectNode) json.readTree(s);
    } catch (Exception e) {
      throw new IllegalArgumentException(e);
    }
  }

  static UUID uid(int n) {
    return UUID.fromString("00000000-0000-0000-0000-%012d".formatted(n));
  }

  static UUID id(JsonNode n, String key) {
    return UUID.fromString(n.path(key).asText());
  }

  static UUID me() {
    return UUID.fromString(SecurityContextHolder.getContext().getAuthentication().getName());
  }

  static void check(boolean ok, int code, String msg) {
    if (!ok) throw new Problem(code, msg, obj());
  }

  static void allow(boolean ok) {
    check(ok, 403, "Нет доступа");
  }

  static void state(boolean ok) {
    check(ok, 409, "Действие недоступно в текущем состоянии");
  }

  static String required(JsonNode n, String k) {
    if (!n.path(k).isTextual() || n.path(k).asText().isBlank())
      throw new Problem(400, "Заполните поле", obj(k, "Обязательное поле"));
    return n.get(k).asText().strip();
  }

  static ObjectNode error(int status, String message, ObjectNode fields) {
    return obj(
        "status",
        status,
        "message",
        message,
        "fields",
        fields,
        "correlationId",
        UUID.randomUUID(),
        "code",
        status == 400 ? "VALIDATION_FAILED" : HttpStatus.valueOf(status).name());
  }

  static ObjectNode page(List<?> list, int page, int size) {
    check(page >= 0 && size > 0, 400, "Неверный номер страницы или размер");
    size = Math.min(size, 100);
    return obj(
        "items",
        list.stream().skip((long) page * size).limit(size).toList(),
        "total",
        list.size(),
        "page",
        page,
        "size",
        size);
  }
}

class Problem extends RuntimeException {
  final int status;
  final ObjectNode fields;

  Problem(int status, String message, ObjectNode fields) {
    super(message);
    this.status = status;
    this.fields = fields;
  }
}

@RestControllerAdvice
class Errors {
  @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
  ResponseEntity<?> notFound() {
    return ResponseEntity.status(404).body(error(404, "Ресурс не найден", obj()));
  }

  @ExceptionHandler(Problem.class)
  ResponseEntity<?> problem(Problem e) {
    return ResponseEntity.status(e.status).body(error(e.status, e.getMessage(), e.fields));
  }

  @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
  ResponseEntity<?> conflict() {
    return ResponseEntity.status(409).body(error(409, "Запись уже существует", obj()));
  }

  @ExceptionHandler({
    IllegalArgumentException.class,
    org.springframework.web.bind.ServletRequestBindingException.class,
    org.springframework.http.converter.HttpMessageNotReadableException.class,
    org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
    org.springframework.web.bind.MethodArgumentNotValidException.class
  })
  ResponseEntity<?> invalid() {
    return ResponseEntity.badRequest().body(error(400, "Проверьте параметры запроса", obj()));
  }
}
