package com.arend.freedom.tools.sqlite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SqlTest {
    private fun one(sql: String) = Sql.split(sql).single()

    @Test fun splitsStatements() {
        assertEquals(listOf("SELECT 1", "SELECT 2"), Sql.split("SELECT 1; SELECT 2;\n;").map { it.sql })
        assertEquals(1, Sql.split("SELECT ';', \"a;b\", [c;d], `e;f`, 'it''s;' -- x;y\n /* ; */").size)
        assertEquals(emptyList<Statement>(), Sql.split(" ; -- only a comment\n /* and another"))
        assertEquals(1, Sql.split("SELECT 'never closed; ").size)
    }

    @Test fun keepsTriggersWhole() {
        val trigger = "CREATE TEMP TRIGGER t AFTER INSERT ON a BEGIN " +
            "UPDATE a SET x = CASE WHEN x > 1 THEN 1 ELSE 2 END; DELETE FROM b; END"
        assertEquals(listOf(trigger, "SELECT 1"), Sql.split("$trigger; SELECT 1").map { it.sql })
    }

    @Test fun knowsWhatAStatementDoes() {
        assertEquals(Kind.QUERY, one("-- note\nselect 1").kind)
        assertEquals(Kind.QUERY, one("WITH a AS (DELETE) SELECT replace(x, 'a', 'b') FROM a").kind)
        assertEquals(Kind.CHANGE, one("WITH a AS (SELECT 1) DELETE FROM b WHERE x IN a").kind)
        assertEquals(Kind.INFO, one("PRAGMA table_info(a)").kind)
        assertEquals(Kind.STRUCTURE, one("VACUUM").kind)
        assertEquals(Kind.TRANSACTION, one("BEGIN").kind)
        assertFalse(one("SELECT 1").mayWrite)
        assertTrue(one("PRAGMA user_version = 3").mayWrite)
    }

    @Test fun warnsAboutDestructiveStatements() {
        assertEquals(Danger.WHOLE_TABLE, one("DELETE FROM a").danger)
        assertEquals(Danger.WHOLE_TABLE, one("UPDATE a SET x = (SELECT y FROM b WHERE b.id = 1)").danger)
        assertEquals(Danger.LOSES_DATA, one("DELETE FROM a WHERE id = 1").danger)
        assertEquals(Danger.WHOLE_TABLE, one("DROP TABLE a").danger)
        assertEquals(Danger.LOSES_DATA, one("DROP INDEX i").danger)
        assertEquals(Danger.LOSES_DATA, one("ALTER TABLE a DROP COLUMN x").danger)
        assertEquals(Danger.LOSES_DATA, one("INSERT OR REPLACE INTO a VALUES (1)").danger)
        assertEquals(Danger.NONE, one("INSERT INTO a VALUES ('DROP TABLE a')").danger)
        assertEquals(Danger.NONE, one("SELECT 'DELETE'").danger)
    }

    @Test fun quotesNames() = assertEquals("\"a\"\"b\"", Sql.quote("a\"b"))

    @Test fun keepsOnlyTheReasonOfAnError() {
        val message = "no such table: x (code 1 SQLITE_ERROR): , while compiling: SELECT * FROM x"
        assertEquals("no such table: x", Sql.reason(message))
        assertEquals("no such table: x", Sql.reason("no such table: x (Sqlite code 1): , while compiling: SELECT 1, (OS error - 2:No such file)"))
        assertEquals("", Sql.reason(null))
    }

    @Test fun recognizesFiles() {
        val head = "SQLite format 3\u0000".encodeToByteArray() + byteArrayOf(16, 0, 1, 1)
        assertEquals(Part.DATABASE, Part.of(head))
        assertFalse(Part.usesWal(head))
        assertTrue(Part.usesWal(head.copyOf().also { it[18] = 2; it[19] = 2 }))
        assertEquals(Part.WAL, Part.of(byteArrayOf(0x37, 0x7f, 0x06, 0x82.toByte())))
        assertEquals(Part.OTHER, Part.of(ByteArray(0)))
        assertEquals(Part.OTHER, Part.of(ByteArray(20)))
    }

    @Test fun alignsRows() {
        val rows = listOf(
            listOf(Cell.Number("1"), Cell.Text("a\nb", 3, false)),
            listOf(Cell.Number("20"), Cell.Text("x".repeat(100), 100, false)),
        )
        val grid = Grid(listOf("id", "text"), rows)
        assertEquals("id  text" + " ".repeat(24), grid.header)
        assertEquals(listOf("1 ", "a b" + " ".repeat(25)), grid.line(rows[0]))
        assertEquals(listOf("20", "x".repeat(27) + "…"), grid.line(rows[1]))
        assertEquals(Grid.MAX_COLUMNS, Grid(List(100) { "c$it" }, emptyList()).shown)
    }

    @Test fun matchesCutCells() {
        assertTrue(Cell.Text("ab", 4, true).startsLike(Cell.Text("abcd", 4, false)))
        assertFalse(Cell.Text("ab", 4, true).startsLike(Cell.Text("xbcd", 4, false)))
        assertFalse(Cell.Null.startsLike(Cell.Number("1")))
    }

    @Test fun dumpsBytes() = assertEquals(
        "0000  53 51 4C 69 74 65 00 FF  SQLite..\n0008  41                       A",
        Dump.of("53514C69746500FF41"),
    )
}
