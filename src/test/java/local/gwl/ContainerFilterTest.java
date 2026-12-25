package local.gwl;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import static org.junit.jupiter.api.Assertions.*;

class ContainerFilterTest {
    private int check(String method,String host,String origin,String path) throws Exception {
        var req=new MockHttpServletRequest(method,path);
        req.setLocalPort(18765);
        req.addHeader("Host",host);
        req.addHeader("Origin",origin);
        req.setContentType("application/json");
        var res=new MockHttpServletResponse();
        new LocalFilter("localhost","app1").doFilter(req,res,new MockFilterChain());
        return res.getStatus();
    }
    @Test void containerOnlyAllowsExactBrowserOriginAndInternalScrape() throws Exception {
        assertEquals(200,check("POST","localhost:18765","http://localhost:18765","/publish"));
        assertEquals(403,check("POST","localhost:18765","http://other.test","/publish"));
        assertEquals(403,check("GET","app1:18765","","/list"));
        assertEquals(200,check("GET","app1:18765","","/actuator/prometheus"));
        assertEquals(403,check("GET","other:18765","","/actuator/prometheus"));
    }
}
