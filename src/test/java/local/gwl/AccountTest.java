package local.gwl;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AccountTest {
    @Test void validateIdentity() {
        assertEquals("reader@example.com",Accounts.email(" Reader@Example.COM "));
        for(String value:new String[]{"bad","a@b","a@b.c@d.com","a b@c.org"})
            assertThrows(IllegalArgumentException.class,()->Accounts.email(value));
        for(String value:new String[]{"12345"," ".repeat(13),"界".repeat(25)})
            assertThrows(IllegalArgumentException.class,()->Accounts.password(value));
        assertEquals("星河",Accounts.nickname(" 星河 "));
        assertThrows(IllegalArgumentException.class,()->Accounts.nickname("<a>"));
    }
}
