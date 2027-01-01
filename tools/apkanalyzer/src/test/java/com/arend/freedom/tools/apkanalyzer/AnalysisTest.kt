package com.arend.freedom.tools.apkanalyzer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalysisTest {

    // --- Permissions ---------------------------------------------------------------------------

    @Test fun marksSensitivePermissionsAndSortsThemFirst() {
        val result = Permissions.classify(
            listOf(
                "android.permission.INTERNET",
                "android.permission.CAMERA",
                "android.permission.ACCESS_FINE_LOCATION",
            ),
        )
        // Dangerous ones first, alphabetical by short name.
        assertEquals(listOf("ACCESS_FINE_LOCATION", "CAMERA", "INTERNET"), result.map { it.short })
        assertTrue(result[0].dangerous)
        assertTrue(result[1].dangerous)
        assertFalse(result[2].dangerous)
    }

    @Test fun dropsDuplicatePermissions() {
        val result = Permissions.classify(listOf("android.permission.CAMERA", "android.permission.CAMERA"))
        assertEquals(1, result.size)
    }

    // --- Strings -------------------------------------------------------------------------------

    @Test fun extractsPrintableRunsOverMinLength() {
        val bytes = "ab\u0000hello world\u0000xy".toByteArray(Charsets.US_ASCII)
        assertEquals(listOf("hello world"), Strings.extract(bytes, minLen = 6))
    }

    @Test fun respectsStringLimit() {
        val bytes = "alpha\u0000bravo\u0000charl\u0000delta".toByteArray(Charsets.US_ASCII)
        assertEquals(2, Strings.extract(bytes, minLen = 5, limit = 2).size)
    }

    // --- Findings ------------------------------------------------------------------------------

    @Test fun findsUrlsAndTrimsTrailingPunctuation() {
        assertEquals(
            listOf("https://example.com/path"),
            Findings.urls(listOf("please visit https://example.com/path.")),
        )
    }

    @Test fun findsValidIpsAndSkipsNoise() {
        val ips = Findings.ips(listOf("host 10.0.0.5, bad 999.1.1.1, local 127.0.0.1"))
        assertEquals(listOf("10.0.0.5"), ips)
    }

    @Test fun findsKnownSecretShapes() {
        val strings = listOf(
            "AIza" + "a".repeat(35),
            "AKIA" + "ABCDEFGHIJ123456",
            "api_key=abcdef0123456789",
        )
        val labels = Findings.secrets(strings).map { it.label }
        assertTrue("Google API key" in labels)
        assertTrue("AWS access key" in labels)
        assertTrue("Possible key/secret" in labels)
    }

    @Test fun truncatesLongSecretSamples() {
        val long = "password=" + "a".repeat(60)
        val sample = Findings.secrets(listOf(long)).first().sample
        assertTrue(sample.endsWith("…"))
        assertTrue(sample.length <= 43)
    }

    // --- ABIs ----------------------------------------------------------------------------------

    @Test fun groupsNativeLibrariesByAbi() {
        val abis = Abi.group(
            listOf(
                "lib/arm64-v8a/libfoo.so",
                "lib/armeabi-v7a/libbar.so",
                "lib/arm64-v8a/libbaz.so",
                "classes.dex",
                "res/layout/main.xml",
            ),
        )
        assertEquals(listOf("arm64-v8a", "armeabi-v7a"), abis.map { it.abi })
        assertEquals(listOf("libbaz.so", "libfoo.so"), abis[0].libs)
    }

    // --- Signing -------------------------------------------------------------------------------

    @Test fun detectsV1FromMetaInfAndV2V3FromBlockIds() {
        val schemes = Signing.schemes(
            metaInf = listOf("META-INF/CERT.RSA", "META-INF/MANIFEST.MF"),
            blockIds = listOf(Signing.BLOCK_V2, Signing.BLOCK_V3),
        )
        assertEquals(listOf("v1", "v2", "v3"), schemes)
    }

    @Test fun noSchemesWhenNothingPresent() {
        assertTrue(Signing.schemes(emptyList(), emptyList()).isEmpty())
    }

    // --- Hashing -------------------------------------------------------------------------------

    @Test fun sha256MatchesKnownVector() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Hashing.sha256Hex("abc".toByteArray(Charsets.US_ASCII)),
        )
    }
}
