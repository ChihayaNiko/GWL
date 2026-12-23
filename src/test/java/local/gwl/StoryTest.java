package local.gwl;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;

class StoryTest {
    @Test void validate() throws Exception {
        String story = Files.readString(Path.of("example.gwl"));
        assertEquals("story", Story.parse(story).get("kind").textValue());
        for (String bad : new String[]{story.replace("\"story\"", "\"save\""),
                story.replace("\"version\": 1", "\"version\": true"),
                story.replace("\"cursor\": 0", "\"cursor\": 999"),
                story.replaceFirst("\\{", "{\"version\":1,"),
                story.replaceFirst("\\{", "{\"image\":1,"),
                story.replace("灯塔", "<script>"), "[]", "null", story+" {}", " ".repeat(1048577)})
            assertThrows(IllegalArgumentException.class, () -> Story.parse(bad));
    }
}
