package local.gwl;

import java.util.HashSet;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StoryCacheTest {
    @Test void spreadExpirationsWithinConfiguredWindow() {
        for(int[] window:new int[][]{{6,10},{90,150},{1200,1800}}) {
            var durations=new HashSet<Long>();
            for(int i=0;i<100;i++) {
                long seconds=StoryCache.jitter(window[0],window[1]).toSeconds();
                assertTrue(seconds>=window[0] && seconds<=window[1]);
                durations.add(seconds);
            }
            assertTrue(durations.size()>1);
        }
    }

    @Test void rejectInvalidAndKnownMissingBeforeDatabaseAccess() {
        var db=mock(JdbcTemplate.class);
        var redis=mock(StoryRedis.class);
        var cache=new StoryCache(db,redis);
        when(redis.missing("31:2")).thenReturn(true);
        assertThrows(IllegalArgumentException.class,()->cache.read(31,-1));
        assertThrows(ResponseStatusException.class,()->cache.read(0,null));
        assertThrows(ResponseStatusException.class,()->cache.read(31,2));
        verifyNoInteractions(db);
        assertEquals(1L,cache.metrics().get("negativeHits"));
    }
}
