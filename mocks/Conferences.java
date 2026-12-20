package cfp;

import static cfp.Data.*;

import com.fasterxml.jackson.databind.node.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@Transactional
@RequestMapping("/api/v1/conferences")
@ConditionalOnProperty(name = "app", havingValue = "mocks")
class Conferences {
  final ConferenceCache cache;
  final Store store;
  final JdbcTemplate db;

  Conferences(ConferenceCache cache, Store store, JdbcTemplate db) {
    this.cache = cache;
    this.store = store;
    this.db = db;
  }

  void account() {
    allow(db.queryForObject("select exists(select from account where id=?)", Boolean.class, me()));
  }

  void notice(UUID user, String message) {
    db.update("insert into inbox_notice(recipient,message) values(?,?)", user, message);
  }

  static Instant time(ObjectNode n, String key) {
    try {
      return Instant.parse(required(n, key));
    } catch (DateTimeException e) {
      throw new Problem(400, "Проверьте дату и время", obj());
    }
  }

  String name(UUID ed) {
    return db.queryForObject("select name from catalog where id=?", String.class, ed);
  }

  void manager(UUID ed) {
    allow(
        db.queryForObject(
            "select exists(select from catalog where id=? and organizer=?)",
            Boolean.class,
            ed,
            me()));
  }

  ObjectNode lock(UUID ed) {
    return store.one("select to_jsonb(c) from catalog c where id=? for update", ed);
  }

  void expire() {
    db.update("update booking set status='EXPIRED' where status='RESERVED' and expires<=now()");
  }

  static final String FREE =
      "capacity-(select count(*) from booking b where b.edition=c.id and (status in"
          + " ('ISSUED','CHECKED_IN') or (status='RESERVED' and expires>now())))";

  @GetMapping("/catalog")
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  Object catalog() {
    account();
    return cache.catalogResponse();
  }

  @GetMapping
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  Object list(@RequestParam(defaultValue = "all") String section) {
    account();
    check(Set.of("tickets", "inbox", "all").contains(section), 400, "Неизвестный раздел");
    var result = obj();
    if (section.equals("all"))
      result.set("events", json.valueToTree(cache.directory().value().events()));
    if (!section.equals("inbox"))
      result.set(
          "tickets",
          json.valueToTree(
              store.rows(
                  """
                  select case when status='RESERVED' and expires<=now()
                    then to_jsonb(b)||jsonb_build_object('status','EXPIRED') else to_jsonb(b) end
                  from booking b where participant=? order by created desc
                  """,
                  me())));
    if (!section.equals("tickets")) {
      result.set(
          "notices",
          json.valueToTree(
              store.rows(
                  "select to_jsonb(n) from inbox_notice n where recipient=? order by id desc limit"
                      + " 100",
                  me())));
      result.set(
          "deliveries",
          json.valueToTree(
              store.rows(
                  "select to_jsonb(d) from delivery d where recipient=? order by id", me())));
    }
    return result;
  }

  @PostMapping
  Object create(@Valid @RequestBody ObjectNode b, HttpServletRequest req) {
    return store.command(
        req,
        b,
        201,
        this::account,
        () -> {
          Instant start = time(b, "starts"), deadline = time(b, "deadline");
          check(
              start.isAfter(deadline) && deadline.isAfter(Instant.now()),
              400,
              "Срок подачи должен быть в будущем и раньше конференции");
          int capacity = b.path("capacity").asInt(), price = b.path("price").asInt(-1);
          check(
              capacity > 0 && price >= 0 && b.path("capacity").isInt() && b.path("price").isInt(),
              400,
              "Проверьте стоимость и число мест");
          String zone = required(b, "zone");
          check(ZoneId.getAvailableZoneIds().contains(zone), 400, "Неизвестный часовой пояс");
          store.lock("account-catalog");
          UUID id = UUID.randomUUID();
          db.update(
              "insert into"
                  + " catalog(id,name,zone,deadline,organizer,venue,description,starts,capacity,price)"
                  + " values(?,?,?,?,?,?,?,?,?,?)",
              id,
              required(b, "name"),
              zone,
              Timestamp.from(deadline),
              me(),
              required(b, "venue"),
              required(b, "description"),
              Timestamp.from(start),
              capacity,
              price);
          db.update(
              "insert into permission(subject,edition,authority) select id,?,case when id=? then"
                  + " 'chair' else 'speaker' end from account",
              id,
              me());
          cache.catalogChanged();
          return obj("id", id);
        });
  }

  @GetMapping("/{ed}/team")
  Object team(@PathVariable UUID ed) {
    manager(ed);
    return obj(
        "reviewers",
        store.rows(
            "select jsonb_build_object('id',a.id,'name',display_name) from account a join"
                + " permission p on a.id=p.subject where edition=? and authority='reviewer' order"
                + " by display_name",
            ed),
        "attendees",
        store.rows(
            "select to_jsonb(b)||jsonb_build_object('name',display_name) from booking b join"
                + " account a on a.id=b.participant where edition=? and status in"
                + " ('ISSUED','CHECKED_IN') order by created",
            ed));
  }

  @PostMapping("/{ed}/reviewers")
  Object reviewer(@PathVariable UUID ed, @Valid @RequestBody ObjectNode b, HttpServletRequest req) {
    return store.command(
        req,
        b,
        200,
        () -> manager(ed),
        () -> {
          var person =
              store.one(
                  "select jsonb_build_object('id',id) from account where email=?",
                  Identity.normalize(required(b, "email")));
          UUID user = id(person, "id");
          check(!user.equals(me()), 409, "Председатель не может назначить себя");
          check(
              db.update(
                      "insert into permission(subject,edition,authority) values(?,?,'reviewer') on"
                          + " conflict do nothing",
                      user,
                      ed)
                  > 0,
              409,
              "Рецензент уже добавлен");
          notice(user, "Вам назначена роль рецензента на конференции «" + name(ed) + "»");
          return person;
        });
  }

  @PostMapping("/{ed}/book")
  Object book(@PathVariable UUID ed, @Valid @RequestBody ObjectNode b, HttpServletRequest req) {
    return store.command(
        req,
        b,
        201,
        this::account,
        () -> {
          var c = lock(ed);
          expire();
          check(
              OffsetDateTime.parse(c.get("starts").asText()).toInstant().isAfter(Instant.now()),
              409,
              "Регистрация закрыта");
          check(
              db.queryForObject("select " + FREE + " from catalog c where id=?", Long.class, ed)
                  > 0,
              409,
              "Все места заняты");
          int amount = c.get("price").asInt();
          var id = UUID.randomUUID();
          db.update(
              "insert into booking(id,edition,participant,amount,status) values(?,?,?,?,?)",
              id,
              ed,
              me(),
              amount,
              amount == 0 ? "ISSUED" : "RESERVED");
          notice(
              me(),
              (amount == 0 ? "Билет выдан" : "Место забронировано на 15 минут") + " · " + name(ed));
          cache.catalogChanged();
          return obj("id", id);
        });
  }

  @PostMapping("/tickets/{id}/{action:cancel|pay|check-in}")
  Object change(
      @PathVariable UUID id,
      @PathVariable String action,
      @Valid @RequestBody ObjectNode b,
      HttpServletRequest req) {
    var ticket = store.one("select to_jsonb(b) from booking b where id=? for update", id);
    var user = id(ticket, "participant");
    var ed = id(ticket, "edition");
    return store.command(
        req,
        b,
        200,
        () -> {
          if (action.equals("check-in")) manager(ed);
          else allow(user.equals(me()));
        },
        () -> {
          String status = ticket.get("status").asText();
          String next;
          switch (action) {
            case "pay" -> {
              state(
                  status.equals("RESERVED")
                      && OffsetDateTime.parse(ticket.get("expires").asText())
                          .toInstant()
                          .isAfter(Instant.now()));
              next = "ISSUED";
            }
            case "check-in" -> {
              state(status.equals("ISSUED"));
              next = "CHECKED_IN";
            }
            default -> {
              state(Set.of("ISSUED", "RESERVED").contains(status));
              next =
                  status.equals("ISSUED") && ticket.get("amount").asInt() > 0
                      ? "REFUNDED"
                      : "CANCELLED";
            }
          }
          db.update("update booking set status=? where id=?", next, id);
          notice(
              user,
              switch (next) {
                    case "REFUNDED" -> "Тестовый возврат выполнен";
                    case "CANCELLED" -> "Регистрация отменена";
                    case "CHECKED_IN" -> "Посещение отмечено";
                    default -> "Тестовая оплата прошла, билет выдан";
                  }
                  + " · "
                  + name(ed));
          if (!action.equals("check-in")) cache.catalogChanged();
          return obj("id", id, "status", next);
        });
  }

  @GetMapping("/{ed}/program")
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  Object program(@PathVariable UUID ed) {
    account();
    return cache.program(ed, me());
  }

  @PostMapping("/{ed}/program/{pid}")
  Object schedule(
      @PathVariable UUID ed,
      @PathVariable UUID pid,
      @Valid @RequestBody ObjectNode b,
      HttpServletRequest req) {
    return store.command(
        req,
        b,
        200,
        () -> manager(ed),
        () -> {
          var c = lock(ed);
          var p =
              store.one(
                  "select data from program where id=? and active and data->>'editionId'=? for"
                      + " update",
                  pid,
                  ed.toString());
          String room = required(b, "room");
          Instant start = time(b, "begins");
          Instant event = OffsetDateTime.parse(c.get("starts").asText()).toInstant();
          Instant end = start.plusSeconds(p.path("snapshot").path("durationMinutes").asInt() * 60L);
          check(
              !start.isBefore(event) && !end.isAfter(event.plusSeconds(86400)),
              400,
              "Доклад должен пройти в течение суток с начала конференции");
          boolean published = b.path("published").asBoolean();
          if (published)
            check(
                !db.queryForObject(
                    """
select exists(select from speaker_plan s join program p on s.proposal=p.id where p.active and s.published and s.proposal<>? and p.data->>'editionId'=? and lower(s.room)=lower(?) and s.begins<? and s.begins+make_interval(mins=>(p.data->'snapshot'->>'durationMinutes')::int)>?)
""",
                    Boolean.class,
                    pid,
                    ed.toString(),
                    room,
                    Timestamp.from(end),
                    Timestamp.from(start)),
                409,
                "В это время зал занят");
          var rehearsal =
              b.path("rehearsal").asText("").isBlank()
                  ? null
                  : Timestamp.from(time(b, "rehearsal"));
          db.update(
              """
insert into speaker_plan(proposal,room,begins,published,curator,rehearsal,material) values(?,?,?,?,?,?,?)
on conflict(proposal) do update set room=excluded.room,begins=excluded.begins,published=excluded.published,curator=excluded.curator,rehearsal=excluded.rehearsal,material=excluded.material
""",
              pid,
              room,
              Timestamp.from(start),
              published,
              b.path("curator").asText(""),
              rehearsal,
              b.path("material").asText(""));
          notice(id(p, "ownerId"), "Обновлены сведения о выступлении · " + name(ed));
          cache.programChanged(ed);
          return obj("id", pid);
        });
  }
}
