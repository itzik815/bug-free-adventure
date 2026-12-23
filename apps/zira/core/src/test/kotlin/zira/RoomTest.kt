package zira

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RoomTest {
    private var t = 1000L
    private val got = HashMap<String, MutableList<JSONObject>>()
    private fun room(practice: Boolean = false) =
        Room({ t }, practice) { c, m -> got.getOrPut(c) { mutableListOf() } += JSONObject(m.toString()) }
    private fun Room.say(c: String, s: String) = receive(c, c == "a", JSONObject(s))
    private fun Room.join(vararg cs: String) = cs.forEach { say(it, """{"t":"hello","name":"$it","key":"key-$it"}""") }
    private fun Room.p(c: String) = players.values.first { it.conn == c }
    private fun last(c: String, type: String) = got[c]?.lastOrNull { it.getString("t") == type }
    private fun sig(vararg bins: Pair<Int, Double>) = JSONArray(DoubleArray(Room.SIG).also { a -> bins.forEach { (i, v) -> a[i] = v } }.toList()).toString()
    private val red = sig(0 to 1.0, 1 to .3); private val blue = sig(14 to 1.0, 15 to .3); private val white = sig(27 to 1.0)
    private fun Room.play() { say("a", """{"t":"start"}"""); t += Room.COUNTDOWN_MS; tick(); assertEquals(Room.Phase.PLAY, phase); t += 10 }
    private fun Room.shoot(c: String, s: String? = null, w: String = "sniper", part: String = "body") {
        t += 1300; say(c, """{"t":"shot","weapon":"$w","part":"$part"${if (s == null) "" else ""","sig":$s"""}}""")
    }
    private fun Room.three() {
        join("a", "b", "c")
        say("a", """{"t":"look","of":"${p("b").id}","sig":$red}"""); say("a", """{"t":"look","of":"${p("c").id}","sig":$blue}""")
        say("b", """{"t":"look","of":"${p("a").id}","sig":$white}""")
    }

    @Test fun twoPhonesNeedNoScanning() {
        val r = room(); r.join("a", "b"); r.play()
        r.shoot("a")
        assertEquals(170, r.p("b").hp); assertEquals(130, last("a", "hit")!!.getInt("dmg")); assertEquals(170, last("b", "hurt")!!.getInt("hp"))
    }

    @Test fun killRespawnAndProtection() {
        val r = room(); r.join("a", "b"); r.play()
        r.shoot("a", part = "head"); r.shoot("a")
        assertFalse(r.p("b").alive); assertEquals(1, r.p("a").kills)
        r.shoot("b"); assertEquals("a dead player cannot shoot", 300, r.p("a").hp)
        r.shoot("a"); assertEquals("down", last("a", "blocked")!!.getString("why"))
        t += Room.RESPAWN_MS; r.tick(); assertTrue(r.p("b").alive)
        r.shoot("a"); assertEquals("safe", last("a", "blocked")!!.getString("why")); assertEquals(300, r.p("b").hp)
        t += Room.SAFE_MS; r.shoot("a"); assertEquals(170, r.p("b").hp)
    }

    @Test fun threePlayersMustBeScannedFirst() {
        val r = room(); r.join("a", "b", "c"); r.say("a", """{"t":"start"}""")
        assertEquals(Room.Phase.LOBBY, r.phase); assertTrue(last("a", "refused")!!.getString("why").contains("לסרוק"))
    }

    @Test fun shirtDecidesWhoIsHit() {
        val r = room(); r.three(); r.play()
        r.shoot("a", blue); assertEquals(300, r.p("b").hp); assertEquals(170, r.p("c").hp)
        r.shoot("a"); assertEquals("only a head: still the same target", 40, r.p("c").hp)
        r.shoot("b"); assertNotNull("no idea who it is", last("b", "unknown")); assertEquals(300, r.p("a").hp)
        r.shoot("a", sig(20 to 1.0)); assertNotNull("a bystander", last("a", "unknown"))
    }

    @Test fun lookAlikesAreReported() {
        val r = room(); r.join("a", "b", "c")
        for (c in listOf("b", "c")) r.say("a", """{"t":"look","of":"${r.p(c).id}","sig":$white}""")
        assertEquals(1, last("a", "state")!!.getJSONArray("similar").length())
    }

    @Test fun noFriendlyFire() {
        val r = room(); r.three(); r.say("a", """{"t":"cfg","teams":true}""")
        r.say("a", """{"t":"set","team":0}"""); r.say("b", """{"t":"set","team":0}"""); r.say("c", """{"t":"set","team":1}"""); r.play()
        r.shoot("a", red); assertEquals(300, r.p("b").hp); assertEquals("friend", last("a", "blocked")!!.getString("why"))
        r.shoot("a", blue); assertEquals(170, r.p("c").hp)
    }

    @Test fun fasterThanTheGunIsIgnored() {
        val r = room(); r.join("a", "b"); r.play()
        repeat(20) { t += 10; r.say("a", """{"t":"shot","weapon":"rifle","part":"body"}""") }
        assertTrue(r.p("b").hp >= 300 - 15 * 4)
    }

    @Test fun lastOneStandingWins() {
        val r = room(); r.join("a", "b"); r.say("a", """{"t":"cfg","lives":1}"""); r.play()
        repeat(3) { r.shoot("b") }
        assertEquals(Room.Phase.END, r.phase); assertEquals(r.p("b").id, last("a", "state")!!.getJSONObject("winner").getString("id"))
    }

    @Test fun droppedPhoneKeepsItsScore() {
        val r = room(); r.join("a", "b"); r.play(); repeat(3) { r.shoot("b") }
        val id = r.p("b").id; r.disconnect("b"); t += 60_000; r.tick()
        r.say("b2", """{"t":"hello","name":"b","key":"key-b"}""")
        assertEquals(id, r.p("b2").id); assertEquals(1, r.p("b2").kills); assertEquals(2, r.players.size)
    }

    @Test fun onlyTheHostControls() {
        val r = room(); r.join("a", "b"); r.say("b", """{"t":"cfg","minutes":20}"""); r.say("b", """{"t":"start"}""")
        assertEquals(5, r.minutes); assertEquals(Room.Phase.LOBBY, r.phase)
    }

    @Test fun timeRunsOutAndTiesHaveNoWinner() {
        val r = room(); r.join("a", "b"); r.play(); t += 5 * 60_000; r.tick()
        assertEquals("", last("a", "state")!!.getJSONObject("winner").getString("id"))
        r.say("a", """{"t":"lobby"}"""); assertEquals(Room.Phase.LOBBY, r.phase)
    }

    @Test fun practiceTargetComesBack() {
        val r = room(true); r.join("a"); r.say("a", """{"t":"start"}"""); t += 3000; r.tick()
        repeat(3) { r.shoot("a") }
        assertFalse(r.players["bot"]!!.alive); t += 2000; r.tick(); assertTrue(r.players["bot"]!!.alive)
    }

    @Test fun garbageIsHarmless() {
        val r = room(); r.join("a", "b"); r.play()
        for (s in listOf("{}", """{"t":"shot"}""", """{"t":"shot","weapon":"cannon"}""", """{"t":"look","of":7,"sig":"x"}""", """{"t":"set","team":"q"}""")) r.say("a", s)
        assertEquals(300, r.p("b").hp)
    }
}
