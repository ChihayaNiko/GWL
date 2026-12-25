package local.gwl;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MonitoringTest {
    @Test void denyByDefaultAndRequireExactBearer() {
        String key="abcd".repeat(16);
        assertFalse(Monitoring.allows("", "Bearer "));
        assertFalse(Monitoring.allows(key,null));
        assertFalse(Monitoring.allows(key,"Bearer "+key+"x"));
        assertTrue(Monitoring.allows(key,"Bearer "+key));
    }
}
