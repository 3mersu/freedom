package com.arend.freedom.tools.hash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BcryptTest {
    /** Made with the Python bcrypt package. */
    @Test fun verifiesHashesMadeElsewhere() {
        val salt = "$2b$04\$abcdefghijklmnopqrstuu"
        mapOf(
            "" to "byCG3zY1GIXMyxfivm.ClDiInHzxjiq",
            "abc" to "Ci15uRb1eH7NAlJ/TgeJertyknQpYn2",
            "senha çã€" to "fxSybIfez/o6E1n5rdOnBxfQT/I8Db6",
            "a".repeat(71) to "MCu.k1vM/ywQwiONaEn3oEMlZoCVBd6",
            "a".repeat(72) to "BzzIgyKkz7xMWYSzkIjUSnxEQFQ0WNe",
        ).forEach { (text, hash) ->
            assertTrue(text, Bcrypt.verify(text, salt + hash))
            assertFalse(text, Bcrypt.verify("x$text", salt + hash))
        }
    }

    @Test fun acceptsTheOtherVersionNames() {
        val hash = Bcrypt.hash("abc", 4)
        listOf("$2a$", "$2y$", "$2$").forEach { assertTrue(it, Bcrypt.verify("abc", hash.replace("$2b$", it))) }
    }

    @Test fun generatesWithRandomSalt() {
        val a = Bcrypt.hash("abc", 5)
        val b = Bcrypt.hash("abc", 5)
        assertFalse(a == b)
        assertTrue(Bcrypt.verify("abc", a))
        assertEquals(5, Bcrypt.parse(a)?.cost)
        assertEquals("bcrypt", HashId.identify(a)?.names?.single())
    }

    @Test fun onlyTheFirst72BytesCount() {
        val long = "é".repeat(40)
        assertTrue(Bcrypt.truncates(long))
        assertFalse(Bcrypt.truncates("a".repeat(72)))
        assertTrue(Bcrypt.verify("é".repeat(36), Bcrypt.hash(long, 4)))
    }

    @Test fun parseAndLimits() {
        val rest = "a".repeat(53)
        assertNull(Bcrypt.parse("$2b$10$" + "a".repeat(52)))
        assertNull(Bcrypt.parse("$2b$99$$rest"))
        assertTrue(Bcrypt.canVerify("$2y$10$$rest"))
        assertFalse(Bcrypt.canVerify("$2y$31$$rest"))
        assertFalse(Bcrypt.canVerify("$2x$10$$rest"))
    }
}
