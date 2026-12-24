package local.gwl;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DiscoveryTest {
    @Test void scores() {
        var counts=new Discovery.Counts(100,5,3,2,1);
        assertEquals(19,counts.score("hot"));
        assertEquals(5,counts.score("downloads"));
        assertEquals(3,counts.score("hearts"));
        assertEquals(2,counts.score("stars"));
        assertEquals(1,counts.score("comments"));
        assertThrows(IllegalArgumentException.class,()->counts.score("previews"));
    }
    @Test void localDate() {
        assertEquals("2026-12-24",Discovery.date(java.time.Instant.parse("2026-12-23T16:00:00Z")).toString());
        assertEquals("2026-12-23",Discovery.date(java.time.Instant.parse("2026-12-23T15:59:59Z")).toString());
    }
}
