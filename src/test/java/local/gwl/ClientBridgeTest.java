package local.gwl;

import org.junit.jupiter.api.Test;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class ClientBridgeTest {
    @Test void matchOnlyReadOnlyStory() throws Exception {
        var story=Story.parse(Files.readString(Path.of("example.gwl")));
        var reply=Story.decode("""
            {"kind":"story","title":"星海尽头的灯塔","mode":"after","compatible":false,"cursor":0,"turns":[{"lines":[]}]}
            """);
        assertFalse(ClientBridge.matches(story,reply));
        ((com.fasterxml.jackson.databind.node.ObjectNode)reply.at("/turns/0")).set("lines",story.get("turns"));
        assertTrue(ClientBridge.matches(story,reply));
        assertFalse(ClientBridge.matches(story,Story.decode(reply.toString().replace("\"story\"","\"save\""))));
        assertFalse(ClientBridge.matches(story,Story.decode(reply.toString().replace("false","true"))));
        assertFalse(ClientBridge.matches(story,Story.decode("{}")));
    }
}
