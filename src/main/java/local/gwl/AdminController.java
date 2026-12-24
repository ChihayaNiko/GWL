package local.gwl;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.util.Map;

@RestController
@RequestMapping("/api")
class AdminController {
    private final AdminService admin;
    AdminController(AdminService admin) { this.admin=admin; }

    @GetMapping("/admin/overview")
    Map<String,?> overview() { return admin.overview(); }

    @GetMapping("/admin/users")
    Map<String,?> users() { return Map.of("items",admin.users()); }

    @GetMapping("/admin/works")
    Map<String,?> works() { return Map.of("items",admin.works()); }

    @GetMapping("/admin/reports")
    Map<String,?> reports() { return Map.of("items",admin.reports(null)); }

    @GetMapping("/my-reports")
    Map<String,?> mine(@AuthenticationPrincipal Identity user) {
        return Map.of("items",admin.reports(user.principal()));
    }

    @GetMapping("/admin/logs")
    Map<String,?> logs() { return Map.of("items",admin.logs()); }

    @PostMapping("/admin/{kind:users|works|reports}/{id}")
    Map<String,?> moderate(@AuthenticationPrincipal Identity actor,@PathVariable String kind,
                           @PathVariable long id,HttpServletRequest req) throws IOException {
        var body=Api.body(req,"action","reason");
        String action=body.get("action").textValue(), reason=body.get("reason").textValue().strip();
        switch(kind) {
            case "users" -> admin.user(actor,id,action,reason);
            case "works" -> admin.work(actor,id,action,reason);
            case "reports" -> admin.report(actor,id,action,reason);
            default -> throw new IllegalArgumentException("无效操作对象");
        }
        return Map.of();
    }
}
