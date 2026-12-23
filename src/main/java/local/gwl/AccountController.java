package local.gwl;

import jakarta.servlet.http.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

@RestController
class AccountController {
    private final Accounts accounts;
    private final boolean test;

    AccountController(Accounts accounts,@Value("${GWL_DB:gwl}") String db) {
        this.accounts=accounts;
        this.test=db.equals("gwl_test");
    }

    private void setCookie(HttpServletResponse res,String token,long seconds) {
        res.addHeader("Set-Cookie",ResponseCookie.from("gwl",token).httpOnly(true)
                .sameSite("Strict").path("/").maxAge(seconds).build().toString());
    }

    @GetMapping(value="/",produces="text/html;charset=UTF-8")
    String home(@CookieValue(defaultValue="") String gwl,HttpServletResponse res) throws IOException {
        if(!gwl.matches("[a-f0-9]{64}")) setCookie(res,Accounts.token(),2592000);
        return new ClassPathResource("static/index.html").getContentAsString(UTF_8);
    }

    private Map<String,?> result(Identity user) {
        return Collections.singletonMap("user",user==null?null:user.privateView());
    }

    @GetMapping("/api/me")
    Map<String,?> me(@AuthenticationPrincipal Identity user,HttpServletResponse res) {
        if(test) res.setHeader("X-GWL-Test","1");
        return result(user);
    }

    @GetMapping("/api/users/{id}")
    Map<String,?> profile(@PathVariable long id) {
        return Map.of("user",accounts.find(id).publicView());
    }

    @PostMapping("/api/{action:register|login|profile|password|logout}")
    Map<String,?> update(@PathVariable String action,@AuthenticationPrincipal Identity user,
                         @CookieValue(defaultValue="") String gwl,HttpServletRequest req,HttpServletResponse res) throws IOException {
        Accounts.Session session;
        switch(action) {
            case "register" -> {
                var o=Api.body(req,"email","nickname","password");
                session=accounts.register(o.get("email").asText(),o.get("nickname").asText(),o.get("password").asText(),gwl);
            }
            case "login" -> {
                var o=Api.body(req,"email","password");
                session=accounts.login(o.get("email").asText(),o.get("password").asText(),gwl);
            }
            case "profile" -> {
                var o=Api.body(req,"nickname","bio","avatar");
                return result(accounts.edit(user,o.get("nickname").asText(),o.get("bio").asText(),o.get("avatar").asText()));
            }
            case "password" -> {
                var o=Api.body(req,"currentPassword","newPassword");
                session=accounts.change(user,o.get("currentPassword").asText(),o.get("newPassword").asText(),gwl);
            }
            default -> {
                Api.body(req);
                accounts.logout(gwl);
                setCookie(res,"",0);
                return result(null);
            }
        }
        setCookie(res,session.token(),2592000);
        return result(session.user());
    }
}
