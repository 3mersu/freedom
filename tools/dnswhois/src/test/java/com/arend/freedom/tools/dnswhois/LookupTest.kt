package com.arend.freedom.tools.dnswhois

import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LookupTest {
    // ---- domain ----

    @Test fun cleansWhatWasPasted() {
        assertEquals("example.com", Domain.clean(" Example.COM. "))
        assertEquals("www.example.com", Domain.clean("https://user@www.example.com:8080/a?b#c"))
        assertEquals("example.com", Domain.clean("someone@example.com"))
        assertEquals("example.com", Domain.clean("https://example.com/@user"))
        assertEquals("xn--caf-dma.com.br", Domain.clean("café.com.br"))
        assertEquals("_dmarc.example.com", Domain.clean("_dmarc.example.com"))
    }

    @Test fun refusesWhatIsNotADomain() {
        listOf("", "localhost", "192.168.0.1", "a..com", "-a.com", "two words.com", "::1", "a".repeat(64) + ".com")
            .forEach { assertNull(it, Domain.clean(it)) }
    }

    @Test fun candidatesStopAtTheRegisteredDomain() {
        assertEquals(listOf("www.example.com", "example.com"), Domain.candidates("www.example.com"))
        assertEquals(listOf("www.example.com.br", "example.com.br"), Domain.candidates("www.example.com.br"))
        assertEquals(listOf("example.com"), Domain.candidates("_dmarc.example.com"))
        assertEquals(listOf("me.uk"), Domain.candidates("me.uk"))
    }

    // ---- DNS messages ----

    private fun bytes(vararg parts: Any): ByteArray = ByteArrayOutputStream().apply {
        parts.forEach { part ->
            when (part) {
                is Int -> write(part)
                is String -> { write(part.length); write(part.toByteArray()) }
                is ByteArray -> write(part)
            }
        }
    }.toByteArray()

    private val question = bytes("example", "com", 0, 0, 1, 0, 1)

    /** Reply about example.com; the name in each answer is a pointer to the question. */
    private fun reply(vararg answers: Pair<Int, ByteArray>, code: Int = 0): ByteArray =
        bytes(0, 0, 0x81, 0x80 or code, 0, 1, 0, answers.size, 0, 0, 0, 0, question) +
            answers.fold(ByteArray(0)) { all, (type, data) ->
                all + bytes(0xC0, 12, 0, type, 0, 1, 0, 0, 1, 44, data.size shr 8, data.size and 0xFF, data)
            }

    private fun value(type: RecordType, data: ByteArray) = Dns.parse(reply(type.code to data)).records.single().value

    @Test fun writesQueries() {
        assertArrayEquals(bytes(0, 0, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, "example", "com", 0, 0, 28, 0, 1), Dns.query("example.com", RecordType.AAAA))
    }

    @Test fun readsEveryType() {
        val record = Dns.parse(reply(1 to bytes(93, 184, 216, 34))).records.single()
        assertEquals(DnsRecord("example.com", RecordType.A, 300, "93.184.216.34"), record)
        assertEquals("10 mail.example.com", value(RecordType.MX, bytes(0, 10, "mail", 0xC0, 12)))
        assertEquals("0 .", value(RecordType.MX, bytes(0, 0, 0)))
        assertEquals("ns1.example.com", value(RecordType.NS, bytes("ns1", 0xC0, 12)))
        assertEquals("other.net", value(RecordType.CNAME, bytes("other", "net", 0)))
        assertEquals("v=spf1 -all", value(RecordType.TXT, bytes("v=spf1", " -all")))
        val numbers = bytes(0xFF, 0xFF, 0xFF, 0xFF, 0, 0, 0, 2, 0, 0, 0, 3, 0, 0, 0, 4, 0, 0, 0, 5)
        assertEquals("ns1.example.com admin.example.com 4294967295 2 3 4 5", value(RecordType.SOA, bytes("ns1", 0xC0, 12, "admin", 0xC0, 12, numbers)))
    }

    @Test fun shortensIpv6() {
        fun ip(vararg groups: Int) = value(RecordType.AAAA, groups.flatMap { listOf((it shr 8).toByte(), it.toByte()) }.toByteArray())
        assertEquals("2001:db8::1", ip(0x2001, 0xdb8, 0, 0, 0, 0, 0, 1))
        assertEquals("::", ip(0, 0, 0, 0, 0, 0, 0, 0))
        assertEquals("fe80::", ip(0xfe80, 0, 0, 0, 0, 0, 0, 0))
        assertEquals("1:0:2:3:4:5:6:7", ip(1, 0, 2, 3, 4, 5, 6, 7))
        assertEquals("1:0:0:2::3", ip(1, 0, 0, 2, 0, 0, 0, 3))
    }

    @Test fun skipsUnknownTypesAndKeepsReading() {
        val records = Dns.parse(reply(46 to ByteArray(30), 1 to bytes(1, 2, 3, 4))).records
        assertEquals(listOf("1.2.3.4"), records.map { it.value })
    }

    @Test fun tellsMissingNamesFromFailures() {
        assertFalse(Dns.parse(reply(code = 3)).exists)
        assertTrue(Dns.parse(reply()).exists)
        assertThrows(IOException::class.java) { Dns.parse(reply(code = 2)) }
    }

    @Test fun brokenMessagesFailCleanly() {
        val good = reply(15 to bytes(0, 10, "mail", 0xC0, 12))
        for (size in 0 until good.size) assertThrows(IOException::class.java) { Dns.parse(good.copyOf(size)) }
        // A name that points to itself.
        assertThrows(IOException::class.java) { Dns.parse(bytes(0, 0, 0x81, 0x80, 0, 1, 0, 0, 0, 0, 0, 0, 0xC0, 12, 0, 1, 0, 1)) }
        assertThrows(IOException::class.java) { Dns.parse("<html>login</html>".toByteArray()) }
    }

    @Test fun joinsTheTypes() {
        val alias = DnsRecord("www.example.com", RecordType.CNAME, 60, "example.com")
        val address = DnsRecord("example.com", RecordType.A, 60, "1.2.3.4")
        val state = LookupViewModel.combine(
            "www.example.com",
            listOf(
                RecordType.A to DnsAnswer(true, listOf(alias, address)),
                RecordType.CNAME to DnsAnswer(true, listOf(alias.copy(ttl = 59))),
                RecordType.MX to DnsAnswer(true, listOf(alias)),
                RecordType.TXT to null,
            ),
        ) as DnsState.Done
        assertEquals(listOf(address, alias), state.records)
        assertEquals(listOf(RecordType.MX), state.none)
        assertEquals(listOf(RecordType.TXT), state.failed)
        assertTrue(LookupViewModel.combine("a.com", listOf(RecordType.A to null)) is DnsState.Failed)
    }

    // ---- RDAP ----

    @Test fun picksTheRdapServer() {
        val servers = Rdap.parseServers(
            """{"version":"1.0","services":[[["com","net"],["https://rdap.example/com/v1/"]],
               [["br"],["http://old.example/","https://rdap.example/br"]],[["zz"],["http://plain.example/"]]]}""",
        )
        assertEquals("https://rdap.example/com/v1/", Rdap.serverFor("a.example.com", servers))
        assertEquals("https://rdap.example/br/", Rdap.serverFor("example.com.br", servers))
        assertNull(Rdap.serverFor("example.zz", servers))
        assertThrows(IOException::class.java) { Rdap.parseServers("<html>") }
    }

    @Test fun readsARegistryWithRegistrant() {
        val r = Rdap.parse(
            """{"objectClassName":"domain","ldhName":"Example.COM.BR","status":["active"],
            "events":[{"eventAction":"registration","eventDate":"2001-02-03T00:00:00Z"},
                      {"eventAction":"expiration","eventDate":"2030-02-03T00:00:00Z"},
                      {"eventAction":"last changed","eventDate":"2025-01-02T10:00:00Z"}],
            "nameservers":[{"ldhName":"A.DNS.BR"},{"ldhName":"b.dns.br."}],
            "secureDNS":{"delegationSigned":true},
            "entities":[{"roles":["registrant"],"publicIds":[{"type":"cnpj","identifier":"00.000.000/0001-00"}],
              "vcardArray":["vcard",[["version",{},"text","4.0"],["fn",{},"text","Empresa Exemplo"],
                ["adr",{},"text",["","","","","","","BR"]]]]}]}""",
            "example.com.br", "rdap.example",
        )
        assertEquals("example.com.br", r.domain)
        assertEquals(listOf("Empresa Exemplo", "CNPJ 00.000.000/0001-00", "BR"), r.registrant)
        assertEquals("2001-02-03T00:00:00Z", r.created)
        assertEquals("2030-02-03T00:00:00Z", r.expires)
        assertEquals(listOf("a.dns.br", "b.dns.br"), r.nameServers)
        assertEquals(true, r.dnssec)
        assertNull(r.registrar)
    }

    @Test fun readsARegistrarAndHidesRedactedData() {
        val json = """{"ldhName":"example.com","links":[{"rel":"self","type":"application/rdap+json","href":"https://a.example/"},
            {"rel":"related","type":"application/rdap+json","href":"https://registrar.example/domain/example.com"}],
            "entities":[{"roles":["registrar"],"vcardArray":["vcard",[["fn",{},"text","Example Registrar, Inc."]]],
              "entities":[{"roles":["abuse"],"vcardArray":["vcard",[["fn",{},"text",""]]]}]},
             {"roles":["registrant"],"vcardArray":["vcard",[["fn",{},"text","REDACTED FOR PRIVACY"],["org",{},"text",["Example Org","Unit"]],
               ["adr",{"cc":"US"},"text",["","","","","","",""]]]]}]}"""
        val r = Rdap.parse(json, "example.com", "rdap.example")
        assertEquals("Example Registrar, Inc.", r.registrar)
        assertEquals(listOf("Example Org, Unit", "US"), r.registrant)
        assertEquals("https://registrar.example/domain/example.com", Rdap.registrarLink(json))
        assertNull(r.created)
    }

    // ---- WHOIS ----

    @Test fun findsTheWhoisServer() {
        assertEquals("whois.nic.io", Whois.parseServer("% IANA WHOIS server\n\ndomain:       IO\n\nwhois:        whois.nic.io\n"))
        assertNull(Whois.parseServer("domain:       ZZ\nstatus:       ACTIVE\n"))
    }

    @Test fun readsWhoisText() {
        val r = Whois.parse(
            """
            % Terms: https://nic.example
            Domain Name: EXAMPLE.IO
            Registrar WHOIS Server: whois.example
            Updated Date: 2025-05-01T00:00:00Z
            Creation Date: 2010-05-01T00:00:00Z
            Registry Expiry Date: 2030-05-01T00:00:00Z
            Registrar: Example Registrar
            Domain Status: clientTransferProhibited https://icann.org/epp#clientTransferProhibited
            Registrant Name: REDACTED FOR PRIVACY
            Registrant Organization: Example Org
            Name Server: NS1.EXAMPLE.IO
            Name Server: NS2.EXAMPLE.IO 192.0.2.1
            >>> Last update of WHOIS database: 2026-01-01T00:00:00Z <<<
            """.trimIndent(),
            "example.io", "whois.nic.io",
        )!!
        assertEquals("Example Registrar", r.registrar)
        assertEquals(listOf("Example Org"), r.registrant)
        assertEquals("2010-05-01T00:00:00Z", r.created)
        assertEquals("2025-05-01T00:00:00Z", r.updated)
        assertEquals("2030-05-01T00:00:00Z", r.expires)
        assertEquals(listOf("ns1.example.io", "ns2.example.io"), r.nameServers)
        assertEquals(listOf("clientTransferProhibited"), r.status)
    }

    @Test fun recognizesUnregisteredDomains() {
        listOf(
            "No match for \"EXAMPLE.TV\".\n>>> Last update <<<",
            "Domain not found.",
            "% No entries found for the selected source(s).",
            "Domain: example.de\nStatus: free",
            "The queried object does not exist: domain not found",
        ).forEach { assertNull(it, Whois.parse(it, "example.zz", "whois.example")) }
        assertThrows(IOException::class.java) { Whois.parse("", "example.zz", "whois.example") }
    }

    @Test fun keepsAnAnswerItCannotRead() {
        val text = "Titular ... Empresa Exemplo"
        assertEquals(text, Whois.parse(text, "example.zz", "whois.example")!!.raw)
    }

    @Test fun readsDays() {
        assertEquals(1_893_456_000_000, day("2030-01-01T23:59:59Z")!!.time)
        assertNull(day("01-Jan-2030"))
    }
}
