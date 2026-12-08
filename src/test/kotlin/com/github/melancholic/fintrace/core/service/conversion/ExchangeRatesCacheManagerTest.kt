package com.github.melancholic.fintrace.core.service.conversion

import com.github.benmanes.caffeine.cache.Caffeine
import com.github.benmanes.caffeine.cache.LoadingCache
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ExchangeRatesCacheManagerTest {

    private val loads = mutableListOf<HistoricalRateKey>()
    private val loadingCache: LoadingCache<HistoricalRateKey, HistoricalRates> =
        Caffeine.newBuilder().build { key ->
            loads += key
            HistoricalRates.of(listOf(usd(JAN_5, "1.0")))
        }
    private val manager = ExchangeRatesCacheManagerImpl(loadingCache)

    @Test
    fun `cache is the loading cache it was given`() {
        assertSame(loadingCache, manager.cache())
    }

    @Test
    fun `a miss loads through the loader once`() {
        val first = manager.cache().get(USD_2026)
        val second = manager.cache().get(USD_2026)

        assertEquals(listOf(USD_2026), loads)
        assertSame(first, second)
    }

    @Test
    fun `replace puts every entry`() {
        val usd = HistoricalRates.of(listOf(usd(JAN_5, "1.10")))
        val rsd = HistoricalRates.of(listOf(rsd(JAN_5, "117.00")))

        manager.replace(mapOf(USD_2026 to usd, RSD_2026 to rsd))

        assertSame(usd, loadingCache.getIfPresent(USD_2026))
        assertSame(rsd, loadingCache.getIfPresent(RSD_2026))
        assertTrue(loads.isEmpty())
    }

    @Test
    fun `replace overwrites an entry already cached`() {
        loadingCache.put(USD_2026, HistoricalRates.of(listOf(usd(JAN_5, "1.10"))))
        val newer = HistoricalRates.of(listOf(usd(JAN_5, "1.20")))

        manager.replace(mapOf(USD_2026 to newer))

        assertSame(newer, loadingCache.getIfPresent(USD_2026))
    }

    @Test
    fun `replace with nothing changes nothing`() {
        val cached = HistoricalRates.of(listOf(usd(JAN_5, "1.10")))
        loadingCache.put(USD_2026, cached)

        manager.replace(emptyMap())

        assertSame(cached, loadingCache.getIfPresent(USD_2026))
        assertEquals(1, loadingCache.estimatedSize())
    }

    @Test
    fun `merge lays fresh rates over the cached year`() {
        loadingCache.put(USD_2026, HistoricalRates.of(listOf(usd(JAN_5, "1.10"), usd(JAN_6, "1.11"))))

        manager.merge(USD_2026, listOf(usd(JAN_6, "1.12"), usd(JAN_7, "1.13")))

        val merged = loadingCache.getIfPresent(USD_2026)!!
        assertEquals(Rate(BigDecimal("1.10"), JAN_5), merged.floor(JAN_5))
        assertEquals(Rate(BigDecimal("1.12"), JAN_6), merged.floor(JAN_6))
        assertEquals(Rate(BigDecimal("1.13"), JAN_7), merged.floor(JAN_7))
        assertEquals(JAN_7, merged.lastDate())
    }

    @Test
    fun `merge leaves the instance it replaced untouched`() {
        val before = HistoricalRates.of(listOf(usd(JAN_5, "1.10"), usd(JAN_6, "1.11")))
        loadingCache.put(USD_2026, before)

        manager.merge(USD_2026, listOf(usd(JAN_6, "1.12"), usd(JAN_7, "1.13")))

        assertNotSame(before, loadingCache.getIfPresent(USD_2026))
        assertEquals(Rate(BigDecimal("1.11"), JAN_6), before.floor(JAN_6))
        assertEquals(JAN_6, before.lastDate())
    }

    @Test
    fun `merge of an absent key inserts nothing and loads nothing`() {
        manager.merge(USD_2026, listOf(usd(JAN_5, "1.10")))

        assertNull(loadingCache.getIfPresent(USD_2026))
        assertTrue(loads.isEmpty())
    }

    @Test
    fun `merge of no rates keeps the cached instance`() {
        val cached = HistoricalRates.of(listOf(usd(JAN_5, "1.10")))
        loadingCache.put(USD_2026, cached)

        manager.merge(USD_2026, emptyList())

        assertSame(cached, loadingCache.getIfPresent(USD_2026))
    }

    @Test
    fun `merge into an empty year starts it`() {
        loadingCache.put(USD_2026, HistoricalRates.EMPTY)

        manager.merge(USD_2026, listOf(usd(JAN_5, "1.10")))

        assertEquals(Rate(BigDecimal("1.10"), JAN_5), loadingCache.getIfPresent(USD_2026)!!.floor(JAN_7))
    }

    @Test
    fun `merge of rates from another year is refused and keeps the cached year`() {
        val cached = HistoricalRates.of(listOf(usd(JAN_5, "1.10")))
        loadingCache.put(USD_2026, cached)

        assertThrows<IllegalArgumentException> {
            manager.merge(USD_2026, listOf(usd(LocalDate.of(2025, 12, 31), "1.09")))
        }

        assertSame(cached, loadingCache.getIfPresent(USD_2026))
    }

    @Test
    fun `merge of rates for another currency is refused and keeps the cached year`() {
        val cached = HistoricalRates.of(listOf(usd(JAN_5, "1.10")))
        loadingCache.put(USD_2026, cached)

        val e = assertThrows<IllegalArgumentException> {
            manager.merge(USD_2026, listOf(usd(JAN_6, "1.11"), rsd(JAN_6, "117.00")))
        }

        assertEquals("Rates of another currency merged into $USD_2026", e.message)
        assertSame(cached, loadingCache.getIfPresent(USD_2026))
    }

    private fun usd(date: LocalDate, rate: String) = ExchangeRate("USD", date, BigDecimal(rate))
    private fun rsd(date: LocalDate, rate: String) = ExchangeRate("RSD", date, BigDecimal(rate))

    private companion object {
        val JAN_5: LocalDate = LocalDate.of(2026, 1, 5)
        val JAN_6: LocalDate = LocalDate.of(2026, 1, 6)
        val JAN_7: LocalDate = LocalDate.of(2026, 1, 7)
        val USD_2026 = HistoricalRateKey("USD", 2026)
        val RSD_2026 = HistoricalRateKey("RSD", 2026)
    }
}
