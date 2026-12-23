package app.myvibe

import app.myvibe.data.WeatherApi
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Talks to the real weather services. Off by default: run with LIVE=1. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveNetworkTest {
    @Test fun findsACityAndItsWeather() {
        assumeTrue(System.getenv("LIVE") == "1")
        val api = WeatherApi()
        val hits = api.searchCity("חיפה")
        println("LIVE cities: $hits")
        val now = System.currentTimeMillis() / 1000
        val f = api.forecast(hits.first().first, now)
        println("LIVE now: ${f.at(now)}, points=${f.points.size}, in 48h: ${f.at(now + 48 * 3600)}")
        assertTrue(f.at(now)!!.temp in -10.0..50.0)
    }
}
