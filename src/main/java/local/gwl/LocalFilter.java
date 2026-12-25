package local.gwl;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.Objects;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@org.springframework.core.annotation.Order(org.springframework.core.Ordered.HIGHEST_PRECEDENCE + 10)
@Component
class LocalFilter extends OncePerRequestFilter {
    private final String browser;
    private final String scrape;
    LocalFilter(@org.springframework.beans.factory.annotation.Value("${gwl.browser-host:127.0.0.1}") String browser,
                @org.springframework.beans.factory.annotation.Value("${gwl.scrape-host:}") String scrape) {
        this.browser=browser;
        this.scrape=scrape;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)
            throws ServletException, IOException {
        String host=browser+":"+req.getLocalPort();
        if(!scrape.isEmpty() && "GET".equals(req.getMethod()) && "/actuator/prometheus".equals(req.getRequestURI()))
            host=scrape+":"+req.getLocalPort();
        if (!host.equals(req.getHeader("Host")) || ("POST".equals(req.getMethod()) &&
                (!("http://"+host).equals(req.getHeader("Origin")) ||
                 !"application/json".equalsIgnoreCase(Objects.toString(req.getContentType(),"").split(";",2)[0])))) {
            res.setStatus(403);
            res.setContentType("application/json");
            res.getWriter().write("{}");
            return;
        }
        res.setHeader("Cache-Control","no-store");
        res.setHeader("X-Content-Type-Options","nosniff");
        res.setHeader("Content-Security-Policy","default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'; object-src 'none'; base-uri 'none'; form-action 'self'");
        chain.doFilter(req,res);
    }

}
