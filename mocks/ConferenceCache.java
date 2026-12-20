package cfp;

import static cfp.Data.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Один процесс каталога. Запросы на холодном ключе ждут одну загрузку. */
@Component
@ConditionalOnProperty(name = "app", havingValue = "mocks")
class ConferenceCache {
  private final Store store;
  private final Clock clock;
  private volatile Entry<Directory> catalog = new Entry<>();
  private final Map<UUID, Entry<List<Slot>>> programs =
      new LinkedHashMap<>(16, .75f, true) {
        protected boolean removeEldestEntry(
            Map.Entry<UUID, ConferenceCache.Entry<List<Slot>>> eldest) {
          return size() > 128;
        }
      };

  ConferenceCache(Store store, Clock clock) {
    this.store = store;
    this.clock = clock;
  }

  static final class Entry<T> {
    private T value;
    private Instant expires = Instant.MIN;

    synchronized Result<T> read(Clock clock, Supplier<T> load) {
      if (clock.instant().isBefore(expires)) return new Result<>(value, true);
      var start = clock.instant();
      value = load.get();
      expires = start.plusSeconds(15);
      return new Result<>(value, false);
    }
  }

  record Result<T>(T value, boolean hit) {}

  record Directory(List<ObjectNode> events, byte[] bytes, String etag) {}

  record Slot(UUID organizer, UUID speaker, ObjectNode brief, ObjectNode detail) {}

  Result<Directory> directory() {
    return catalog.read(
        clock,
        () -> {
          var events =
              store.rows(
                  """
                  select to_jsonb(c)||jsonb_build_object('free',c.capacity-coalesce(b.taken,0))
                  from catalog c left join (
                   select edition,count(*) as taken from booking
                   where status in ('ISSUED','CHECKED_IN') or (status='RESERVED' and expires>now())
                   group by edition
                  ) b on b.edition=c.id order by c.starts,c.id
                  """);
          var bytes = obj("events", events).toString().getBytes(StandardCharsets.UTF_8);
          try {
            String etag =
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            return new Directory(events, bytes, etag);
          } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
          }
        });
  }

  ResponseEntity<byte[]> catalogResponse() {
    var result = directory();
    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_JSON)
        .cacheControl(CacheControl.noCache().cachePrivate())
        .varyBy(HttpHeaders.AUTHORIZATION)
        .header("X-Conference-Cache", result.hit() ? "HIT" : "MISS")
        .eTag(result.value().etag())
        .body(result.value().bytes());
  }

  private List<Slot> loadProgram(UUID ed) {
    return store.db.query(
        """
        select c.organizer,p.data->>'ownerId',
          jsonb_build_object('id',p.id,'content',p.data->'snapshot','ownerId',p.data->'ownerId',
            'room',s.room,'begins',s.begins,'published',coalesce(s.published,false)),
          coalesce(to_jsonb(s),'{}')
        from program p join catalog c on (p.data->>'editionId')::uuid=c.id
        left join speaker_plan s on s.proposal=p.id
        where c.id=? and p.active order by s.begins,p.id
        """,
        (rs, i) -> {
          var brief = parse(rs.getString(3));
          return new Slot(
              rs.getObject(1, UUID.class),
              UUID.fromString(rs.getString(2)),
              brief,
              brief.deepCopy().setAll(parse(rs.getString(4))));
        },
        ed);
  }

  ResponseEntity<?> program(UUID ed, UUID user) {
    Entry<List<Slot>> entry;
    synchronized (programs) {
      entry = programs.computeIfAbsent(ed, key -> new Entry<>());
    }
    var cached = entry.read(clock, () -> loadProgram(ed));
    // Кэш содержит исходные строки. Права и видимость проверяются при каждом чтении.
    var visible = new ArrayList<ObjectNode>();
    for (var slot : cached.value()) {
      if (user.equals(slot.organizer()) || user.equals(slot.speaker())) visible.add(slot.detail());
      else if (slot.brief().path("published").asBoolean()) visible.add(slot.brief());
    }
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .header("X-Conference-Cache", cached.hit() ? "HIT" : "MISS")
        .body(visible);
  }

  private static void committed(Runnable action) {
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          public void afterCommit() {
            action.run();
          }
        });
  }

  // Отсоединяем старую запись, чтобы незавершённое чтение не вернуло её в кэш.
  void catalogChanged() {
    committed(() -> catalog = new Entry<>());
  }

  void programChanged(UUID ed) {
    committed(
        () -> {
          synchronized (programs) {
            programs.remove(ed);
          }
        });
  }
}
