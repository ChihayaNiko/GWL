package local.gwl;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.*;

@Configuration
class SecurityRules {
    private void error(HttpServletResponse res,int code,String message) throws IOException {
        res.setStatus(code);
        res.setContentType("application/json;charset=UTF-8");
        res.getWriter().write("{\"error\":\""+message+"\"}");
    }

    @Bean
    SecurityFilterChain chain(HttpSecurity http,UserRepository users,
            @org.springframework.beans.factory.annotation.Value("${GWL_MONITOR_TOKEN:}") String token) throws Exception {
        var cookieFilter=new OncePerRequestFilter() {
            @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)
                    throws IOException,ServletException {
                if(req.getCookies()!=null && !req.getRequestURI().startsWith("/assets/")) {
                    Arrays.stream(req.getCookies()).filter(c->c.getName().equals("gwl")).findFirst()
                            .map(Cookie::getValue).filter(t->t.matches("[a-f0-9]{64}"))
                            .flatMap(t->users.authenticated(Accounts.digest(t)))
                            .ifPresent(u->SecurityContextHolder.getContext().setAuthentication(
                                    new UsernamePasswordAuthenticationToken(u,null,
                                            List.of(new SimpleGrantedAuthority("ROLE_"+u.role())))));
                }
                chain.doFilter(req,res);
            }
        };
        // LocalFilter enforces exact loopback Host and same-origin JSON on every POST.
        return http.csrf(c->c.disable()).cors(c->c.disable()).logout(c->c.disable())
                .sessionManagement(c->c.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(c->c.disable())
                .addFilterBefore(cookieFilter,AnonymousAuthenticationFilter.class)
                .authorizeHttpRequests(a->a
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET,"/actuator/prometheus","/actuator/health")
                        .access((auth,ctx)->new org.springframework.security.authorization.AuthorizationDecision(
                            Monitoring.allows(token,ctx.getRequest().getHeader("Authorization"))))
                        .requestMatchers("/api/admin/**","/api/reports","/api/reports/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET,"/","/assets/**","/api/me","/api/rankings","/api/recommendations","/api/users/*","/api/games",
                                "/ws/danmaku/*/*","/api/works/*/danmaku","/api/works/*/compatibility","/api/users/*/social","/api/works/*/versions","/api/works/*/comments","/list","/preview/*","/download/*").permitAll()
                        .requestMatchers(HttpMethod.POST,"/api/works/*/client","/api/login","/api/register").permitAll()
                        .requestMatchers(HttpMethod.POST,"/publish","/withdraw","/star","/report","/api/logout","/api/password","/api/profile").authenticated()
                        .requestMatchers(HttpMethod.GET,"/api/my-reports","/api/subscriptions","/api/following","/api/notifications","/api/studio").authenticated()
                        .requestMatchers(HttpMethod.POST,"/api/works/*/danmaku","/api/danmaku/*/*","/api/works/*/subscription","/api/works/*/edit","/api/works/*/versions",
                                "/api/works/*/comments","/api/works/*/like","/api/comments/*/delete",
                                "/api/users/*/follow","/api/notifications/read").authenticated()
                        .anyRequest().denyAll())
                .exceptionHandling(c->c.authenticationEntryPoint((r,s,e)->error(s,401,"请先登录"))
                        .accessDeniedHandler((r,s,e)->error(s,403,"没有操作权限"))).build();
    }
}
