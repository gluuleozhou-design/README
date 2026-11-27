package dev.wraith.agent;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentOptionsTest {

    @Test
    void roundTripsEncodedPaths() {
        String raw = "client=" + AgentOptions.encode("/home/My Games/wraith;v=1.jar")
                + ";mode=attach;bootstrap=true";
        AgentOptions o = AgentOptions.parse(raw);
        assertEquals("/home/My Games/wraith;v=1.jar", o.get("client"));
        assertEquals("attach", o.get("mode"));
        assertTrue(o.flag("bootstrap", false));
        assertEquals("/home/My Games/wraith;v=1.jar", o.clientJar().toString());
    }

    @Test
    void emptyAndNullAreSafe() {
        assertNull(AgentOptions.parse("").clientJar());
        assertNull(AgentOptions.parse(null).logFile());
        assertTrue(AgentOptions.parse(null).flag("bootstrap", true));
    }

    @Test
    void flagParsing() {
        AgentOptions o = AgentOptions.parse("a=true;b=false;c=1;d=yes;e");
        assertTrue(o.flag("a", false));
        assertTrue(!o.flag("b", true));
        assertTrue(o.flag("c", false));
        assertTrue(o.flag("d", false));
        assertEquals("", o.get("e"));
    }
}
