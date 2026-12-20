package cfp;

import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import org.junit.jupiter.api.Test;

class ConferenceCacheTest {
  @Test
  void expiresAtBoundaryAndDoesNotCacheErrors() {
    var entry = new ConferenceCache.Entry<String>();
    var clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
    assertFalse(entry.read(clock, () -> "first").hit());
    assertEquals(
        "first",
        entry
            .read(Clock.offset(clock, Duration.ofMillis(14999)), () -> fail("Повторное чтение"))
            .value());
    var expired = Clock.offset(clock, Duration.ofSeconds(15));
    assertThrows(
        IllegalStateException.class,
        () ->
            entry.read(
                expired,
                () -> {
                  throw new IllegalStateException();
                }));
    assertEquals("new", entry.read(expired, () -> "new").value());
  }
}
