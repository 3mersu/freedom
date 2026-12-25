package com.arend.freedom.tools.encoder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class JwtTest {
    private fun part(json: String) = Codecs.toBase64(json, urlSafe = true)

    @Test fun readsTheExampleOfTheStandard() {
        // RFC 7519, section 3.1.
        val token = "eyJ0eXAiOiJKV1QiLA0KICJhbGciOiJIUzI1NiJ9" +
            ".eyJpc3MiOiJqb2UiLA0KICJleHAiOjEzMDA4MTkzODAsDQogImh0dHA6Ly9leGFtcGxlLmNvbS9pc19yb290Ijp0cnVlfQ" +
            ".dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val jwt = Jwt.parse(token)!!
        assertEquals("{\n  \"typ\": \"JWT\",\n  \"alg\": \"HS256\"\n}", jwt.header)
        assertEquals("{\n  \"iss\": \"joe\",\n  \"exp\": 1300819380,\n  \"http://example.com/is_root\": true\n}", jwt.payload)
        assertEquals("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk", jwt.signature)
        assertEquals(1300819380L, jwt.expires)
        assertNull(jwt.issued)
        assertEquals(jwt, Jwt.parse("Bearer $token\n"))
    }

    @Test fun unsignedAndEncrypted() {
        val header = part("""{"alg":"none"}""")
        assertEquals("", Jwt.parse("$header.${part("{}")}.")!!.signature)
        val jwe = Jwt.parse("$header.a.b.c.d")
        assertNotNull(jwe)
        assertNull(jwe!!.payload)
    }

    @Test fun rejectsOtherText() {
        val header = part("""{"alg":"none"}""")
        for (s in listOf("", "hello", "a.b.c", "$header.", header, "$header.${part("[1]")}.x", "$header.!!.x")) assertNull(s, Jwt.parse(s))
    }

    @Test fun datesCanHaveFractions() {
        val jwt = Jwt.parse("${part("{}")}.${part("""{"iat":1700000000.5,"nbf":"x"}""")}.")!!
        assertEquals(1700000000L, jwt.issued)
        assertNull(jwt.notBefore)
    }

    @Test fun prettyKeepsValues() {
        assertEquals(
            "{\n  \"a\": [\n    1,\n    {}\n  ],\n  \"b\": \"x, {y}: \\\" / \",\n  \"n\": 12345678901234567890\n}",
            Jwt.pretty("""{"a":[1,{ }],"b":"x, {y}: \" / ","n":12345678901234567890}"""),
        )
    }
}
