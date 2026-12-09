package com.cleanvpn;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class ConfigTextTest {
    private static final String CONFIG = "[Interface]\nPrivateKey = abc\nAddress = 10.8.0.2/32\n\n"
            + "[Peer]\nPublicKey = def\nEndpoint = vpn.example.com:51820\nAllowedIPs = 0.0.0.0/0, ::/0\n";

    @Test
    public void findsEndpointAndHost() {
        assertEquals("vpn.example.com:51820", ConfigText.endpoint(CONFIG));
        assertEquals("vpn.example.com", ConfigText.host("vpn.example.com:51820"));
        assertEquals("203.0.113.5", ConfigText.host("203.0.113.5:51820"));
        assertEquals("2001:db8::1", ConfigText.host("[2001:db8::1]:51820"));
        assertEquals("vpn.example.com", ConfigText.endpoint("endpoint=vpn.example.com").split(":")[0]);
        assertNull(ConfigText.endpoint("[Interface]\nPrivateKey = abc\n"));
        assertNull(ConfigText.host(null));
    }

    @Test
    public void suggestsNames() {
        assertEquals("phone", ConfigText.suggestName("phone.conf", CONFIG));
        assertEquals("home", ConfigText.suggestName("home.CONF", CONFIG));
        assertEquals("vpn.example.com", ConfigText.suggestName(null, CONFIG));
        assertEquals("My VPN", ConfigText.suggestName(null, "[Interface]\n"));
    }

    @Test
    public void formatsBytes() {
        assertEquals("0 B", ConfigText.bytes(0));
        assertEquals("1023 B", ConfigText.bytes(1023));
        assertEquals("1.0 KB", ConfigText.bytes(1024));
        assertEquals("15 MB", ConfigText.bytes(15L * 1024 * 1024));
        assertEquals("2.5 GB", ConfigText.bytes(2560L * 1024 * 1024));
    }

    @Test
    public void formatsDuration() {
        assertEquals("00:00", ConfigText.duration(0));
        assertEquals("01:05", ConfigText.duration(65_000));
        assertEquals("1:00:01", ConfigText.duration(3_601_000));
    }
}
