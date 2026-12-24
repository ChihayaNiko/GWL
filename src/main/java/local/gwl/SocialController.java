package local.gwl;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.util.Map;

@RestController
@RequestMapping("/api")
class SocialController {
    private final SocialService service;
    SocialController(SocialService service) { this.service=service; }

    @GetMapping("/works/{id}/comments")
    Map<String,?> comments(@PathVariable long id) {
        return Map.of("items",service.comments(id));
    }

    @PostMapping("/works/{id}/comments")
    Map<String,?> comment(@PathVariable long id,@AuthenticationPrincipal Identity user,HttpServletRequest req) throws IOException {
        var body=Api.body(req,"text","parentId");
        var parent=body.get("parentId");
        Story.check(parent.isIntegralNumber() && parent.canConvertToLong() && parent.longValue()>=0,"回复编号无效");
        return Map.of("id",service.comment(user,id,body.get("text").textValue(),parent.longValue()));
    }

    @PostMapping("/comments/{id}/delete")
    Map<String,?> delete(@PathVariable long id,@AuthenticationPrincipal Identity user,HttpServletRequest req) throws IOException {
        Api.body(req);
        service.delete(user,id);
        return Map.of();
    }

    @PostMapping("/works/{id}/like")
    Map<String,?> like(@PathVariable long id,@AuthenticationPrincipal Identity user,HttpServletRequest req) throws IOException {
        Api.body(req);
        return service.like(user,id);
    }

    @GetMapping("/users/{id}/social")
    Map<String,?> social(@PathVariable long id,@AuthenticationPrincipal Identity user) {
        return service.social(user,id);
    }

    @PostMapping("/users/{id}/follow")
    Map<String,?> follow(@PathVariable long id,@AuthenticationPrincipal Identity user,HttpServletRequest req) throws IOException {
        Api.body(req);
        service.follow(user,id);
        return Map.of();
    }

    @GetMapping("/following")
    Map<String,?> following(@AuthenticationPrincipal Identity user) {
        return Map.of("items",service.following(user));
    }

    @GetMapping("/notifications")
    Map<String,?> notifications(@AuthenticationPrincipal Identity user) {
        return Map.of("items",service.notifications(user));
    }

    @PostMapping("/notifications/read")
    Map<String,?> read(@AuthenticationPrincipal Identity user,HttpServletRequest req) throws IOException {
        Api.body(req);
        service.read(user);
        return Map.of();
    }
}
