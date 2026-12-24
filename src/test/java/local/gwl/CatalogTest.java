package local.gwl;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class CatalogTest {
    @Test void normalizeTags() {
        assertEquals(List.of("夏天","海岸"), Catalog.tags(" 夏天，海岸,夏天 "));
        assertEquals(List.of(), Catalog.tags(""));
        for(String bad : List.of("a,,b","a,b,c,d,e,f,g","字".repeat(17),"<script>"))
            assertThrows(IllegalArgumentException.class,()->Catalog.tags(bad));
    }
    @Test void validateMetadata() {
        assertEquals("星海",Catalog.game("  星海 "));
        assertThrows(IllegalArgumentException.class,()->Catalog.game(" "));
        assertThrows(IllegalArgumentException.class,()->Catalog.note("  ",true));
        assertThrows(IllegalArgumentException.class,()->Catalog.note("星".repeat(301),true));
    }
}
