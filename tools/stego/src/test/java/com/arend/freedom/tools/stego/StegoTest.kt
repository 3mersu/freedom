package com.arend.freedom.tools.stego

import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class StegoTest {
    private val random = Random(7)

    private fun picture(width: Int = 120, height: Int = 90, alpha: Boolean = false) =
        PngCarrier(width, height, alpha, random.nextBytes(width * height * PngCarrier.channels(alpha)))

    private fun wav(bits: Int = 16, samples: Int = 20_000, format: Int = 1): ByteArray {
        val data = random.nextBytes(samples * bits / 8)
        val tail = "LIST".toByteArray() + byteArrayOf(4, 0, 0, 0) + "end!".toByteArray()
        return ByteBuffer.allocate(44 + data.size + tail.size).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + data.size + tail.size).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(format.toShort()).putShort(1).putInt(44_100).putInt(44_100 * bits / 8)
            .putShort((bits / 8).toShort()).putShort(bits.toShort())
            .put("data".toByteArray()).putInt(data.size).put(data).put(tail).array()
    }

    private fun Carrier.saved() = ByteArrayOutputStream().also(::write).toByteArray()

    private fun expect(problem: Problem, block: () -> Unit) {
        try {
            block()
        } catch (e: StegoException) {
            assertEquals(problem, e.problem)
            return
        }
        fail("expected $problem")
    }

    @Test fun fileSurvivesInPng() {
        for (alpha in listOf(false, true)) {
            val secret = random.nextBytes(3_000)
            val carrier = picture(alpha = alpha)
            Stego.hide(carrier, "senha çã", Secret("plano.zip", secret))
            // Decomposed accents are the same password.
            val found = Stego.reveal(PngCarrier.read(carrier.saved().inputStream()), "senha c\u0327a\u0303")
            assertEquals("plano.zip", found.name)
            assertArrayEquals(secret, found.data)
        }
    }

    @Test fun messageSurvivesInWav() {
        for (bits in listOf(8, 16, 24, 32)) {
            val original = wav(bits)
            val carrier = WavCarrier.read(original.copyOf())
            Stego.hide(carrier, "k", Secret(null, "olá, mundo".toByteArray()))
            val saved = carrier.saved()
            val found = Stego.reveal(WavCarrier.read(saved), "k")
            assertNull(found.name)
            assertEquals("olá, mundo", String(found.data))
            // Only the lowest bit of samples may change: header, other chunks and higher bytes stay.
            assertEquals(original.size, saved.size)
            for (i in saved.indices) {
                val isSample = i in 44 until 44 + 20_000 * bits / 8 && (i - 44) % (bits / 8) == 0
                assertEquals(original[i].toInt() and (if (isSample) 0xFE else 0xFF), saved[i].toInt() and (if (isSample) 0xFE else 0xFF))
            }
        }
    }

    @Test fun pixelsChangeByAtMostOneAndTransparencyNever() {
        val carrier = picture(alpha = true)
        val before = carrier.bytes.copyOf()
        Stego.hide(carrier, "k", Secret("a", random.nextBytes(3_900)))
        before.indices.forEach { i ->
            val change = abs((before[i].toInt() and 0xFF) - (carrier.bytes[i].toInt() and 0xFF))
            assertTrue(change <= if (i % 4 == 3) 0 else 1)
        }
        assertTrue(!before.contentEquals(carrier.bytes))
    }

    @Test fun wrongPasswordOrNothingHidden() {
        val carrier = picture()
        expect(Problem.NOTHING_FOUND) { Stego.reveal(carrier, "a") }
        Stego.hide(carrier, "a", Secret(null, byteArrayOf(1)))
        expect(Problem.NOTHING_FOUND) { Stego.reveal(carrier, "b") }
        expect(Problem.NOTHING_FOUND) { Stego.reveal(picture(2, 2), "a") }
    }

    @Test fun changedPixelsAreDetected() {
        val carrier = picture()
        Stego.hide(carrier, "a", Secret("x", random.nextBytes(3_500)))
        // Far more of the slots hold the body than the header.
        for (slot in 200 until 32_400 step 1_500) carrier.set(slot, 1 - carrier.get(slot))
        try {
            Stego.reveal(carrier, "a")
            fail("damage not detected")
        } catch (e: StegoException) {
            assertTrue(e.problem == Problem.DAMAGED || e.problem == Problem.NOTHING_FOUND)
        }
    }

    @Test fun fillsTheCarrierButNoMore() {
        val carrier = picture()
        val capacity = Stego.capacity(carrier.slots)
        val before = carrier.bytes.copyOf()
        expect(Problem.CARRIER_FULL) { Stego.hide(carrier, "a", Secret("x", random.nextBytes(capacity))) }
        assertArrayEquals(before, carrier.bytes)
        // Random data does not compress; leave room for the name and the deflate framing.
        val secret = random.nextBytes(capacity - 20)
        Stego.hide(carrier, "a", Secret("x", secret))
        assertArrayEquals(secret, Stego.reveal(carrier, "a").data)
    }

    @Test fun shuffleVisitsEverySlotOnce() {
        for (size in listOf(1, 2, 3, 5, 64, 65, 1_000, 70_001)) {
            val shuffle = Shuffle(size, random.nextBytes(32))
            assertEquals(size, (0 until size).map { shuffle[it] }.toSet().size)
        }
    }

    @Test fun pbkdf2MatchesTheStandard() {
        val salt = random.nextBytes(16)
        val expected = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec("freedom".toCharArray(), salt, 1_000, 256)).encoded
        assertArrayEquals(expected, Stego.pbkdf2("freedom".toByteArray(), salt, 1_000))
    }

    /** Other programs must see the same pixels, and what they save must be readable here. */
    @Test fun pngMatchesOtherSoftware() {
        for (alpha in listOf(false, true)) {
            val ours = picture(alpha = alpha)
            val image = ImageIO.read(ByteArrayInputStream(ours.saved()))
            val bpp = PngCarrier.channels(alpha)
            for (y in 0 until ours.height) for (x in 0 until ours.width) {
                val at = (y * ours.width + x) * bpp
                val argb = image.getRGB(x, y)
                assertEquals(ours.bytes[at], (argb shr 16).toByte())
                assertEquals(ours.bytes[at + 1], (argb shr 8).toByte())
                assertEquals(ours.bytes[at + 2], argb.toByte())
                if (alpha) assertEquals(ours.bytes[at + 3], (argb shr 24).toByte())
            }
            val theirs = ByteArrayOutputStream()
            val copy = BufferedImage(ours.width, ours.height, if (alpha) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
            for (y in 0 until ours.height) for (x in 0 until ours.width) copy.setRGB(x, y, image.getRGB(x, y))
            ImageIO.write(copy, "png", theirs)
            assertArrayEquals(ours.bytes, PngCarrier.read(theirs.toByteArray().inputStream()).bytes)
        }
    }

    @Test fun badFilesAreRefused() {
        expect(Problem.UNSUPPORTED) { WavCarrier.read(wav(bits = 32, format = 3)) }
        expect(Problem.UNSUPPORTED) { WavCarrier.read(ByteArray(50)) }
        expect(Problem.DAMAGED) { WavCarrier.read(wav().copyOf(30)) }
        expect(Problem.UNSUPPORTED) { PngCarrier.read(ByteArray(50).inputStream()) }
        val png = picture().saved()
        expect(Problem.DAMAGED) { PngCarrier.read(png.copyOf(png.size / 2).inputStream()) }
        expect(Problem.DAMAGED) { PngCarrier.read(png.copyOf(20).inputStream()) }
    }
}
