package org.readera.openreadera.catalog

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BypassDnsTest {
    @Test fun onlyListedDomainsAndTheirSubdomainsUseDohFirst() {
        assertTrue(BypassDns.usesDohFirst("libgen.li"))
        assertTrue(BypassDns.usesDohFirst("ww2.ebookelo.com"))
        assertFalse(BypassDns.usesDohFirst("notlibgen.li"))
        assertFalse(BypassDns.usesDohFirst("libgen.li.example.com"))
    }
}
