/*
 * Copyright (C) 2026
 *
 * This file is part of Open Messages.
 *
 * Open Messages is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Open Messages is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Open Messages.  If not, see <http://www.gnu.org/licenses/>.
 */
package io.openmessages.mms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DirectMmsDownloadTest {
    @Test
    fun downloadedMmsAreToldFromPages() {
        assertTrue(byteArrayOf(0x8C.toByte(), 0x84.toByte(), 0x98.toByte()).isMms())
        assertFalse("<html>".toByteArray().isMms())
        assertFalse(ByteArray(0).isMms())
    }

    @Test
    fun carrierHeadersAreFilledIn() {
        val headers = carrierHeaders("X-MDN: ##LINE1##|X-Short: ##LINE1NOCOUNTRYCODE##|X-Url: http://a.example:80/") {
            "+1 555 010 0123"
        }
        assertEquals(
            mapOf("X-MDN" to "15550100123", "X-Short" to "5550100123", "X-Url" to "http://a.example:80/"), headers
        )
    }

    @Test
    fun carrierHeadersMissingSomethingAreLeftOut() {
        assertEquals(mapOf("X-Plain" to "yes"), carrierHeaders("X-MDN: ##LINE1##|X-Plain: yes||X-Empty:") { "" })
        assertEquals(emptyMap<String, String>(), carrierHeaders("X-Id: ##NAI##") { "+15550100123" })
    }

    @Test
    fun proxiesAreThoseOfTheCarrierOnly() {
        val lines = listOf("# 00101 first", "00101 10.0.0.1:8080 proxy.example:80", "001011 10.0.0.2:9201")
        assertEquals(listOf("10.0.0.1" to 8080, "proxy.example" to 80), MmsProxies.find(lines.asSequence(), "00101"))
        assertEquals(listOf("10.0.0.2" to 9201), MmsProxies.find(lines.asSequence(), "001011"))
        assertEquals(emptyList<Pair<String, Int>>(), MmsProxies.find(lines.asSequence(), "00102"))
        assertEquals(emptyList<Pair<String, Int>>(), MmsProxies.find(lines.asSequence(), ""))
    }

    @Test
    fun everyKnownCarrierCanBeRead() {
        val lines = File("src/main/assets/mms_proxies.txt").readLines()
        val carriers = lines.filterNot { it.startsWith("#") }.map { it.substringBefore(' ') }
        assertEquals(carriers.distinct(), carriers)
        carriers.forEach { carrier ->
            assertTrue(carrier, carrier.matches(Regex("\\d{5,6}")))
            val proxies = MmsProxies.find(lines.asSequence(), carrier)
            assertTrue(carrier, proxies.isNotEmpty() && proxies.all { (host, port) -> host.isNotEmpty() && port in 1..65535 })
        }
    }
}
