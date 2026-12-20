package cfp;

import static cfp.Data.*;
import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import org.junit.jupiter.api.Test;

class PolicyTest {
  @Test
  void deadline() {
    var deadline = Instant.parse("2026-01-01T00:00:00Z");
    for (long delta : new long[] {-1, 0, 1}) {
      var catalog = new CatalogClient(Clock.fixed(deadline.plusNanos(delta), ZoneOffset.UTC));
      assertEquals(delta < 0, catalog.open(obj("published", true, "deadline", deadline)));
    }
  }
}
