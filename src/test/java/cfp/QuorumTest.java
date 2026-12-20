package cfp;

import static cfp.Data.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class QuorumTest {
  @Test
  void latestActiveOnly() {
    var c = obj("version", 1);
    var a = obj("id", uid(1), "reviewerId", uid(3), "status", "ACTIVE");
    var r = obj("id", uid(5), "assignmentId", uid(1), "version", 1);
    var reviews = List.of(r, r.deepCopy().put("id", uid(6).toString()));
    assertEquals(List.of(uid(6)), QuorumService.basis(c, List.of(a), reviews));
    assertTrue(QuorumService.basis(c.put("version", 2), List.of(a), reviews).isEmpty());
    assertTrue(
        QuorumService.basis(c.put("version", 1), List.of(a.put("status", "COI")), reviews)
            .isEmpty());
  }
}
