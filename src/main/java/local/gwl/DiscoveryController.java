package local.gwl;

import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class DiscoveryController {
    private final Discovery discovery;
    DiscoveryController(Discovery discovery) { this.discovery=discovery; }

    @GetMapping("/studio")
    Map<String,?> studio(@AuthenticationPrincipal Identity user,@RequestParam(defaultValue="7") int days,
                         @RequestParam(required=false) Long workId) {
        return discovery.studio(user,days,workId);
    }

    @GetMapping("/rankings")
    Map<String,?> rankings(@RequestParam(defaultValue="7") int days,@RequestParam(defaultValue="hot") String metric,
                           @RequestParam(required=false) Long gameId) {
        return Map.of("items",discovery.rankings(days,metric,gameId));
    }

    @GetMapping("/recommendations")
    Map<String,?> recommendations(@AuthenticationPrincipal Identity user,@RequestParam(required=false) Long workId) {
        return Map.of("items",discovery.recommendations(user,workId));
    }
}
