package zira

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** What each weapon may do. The phones hold the matching look and feel in weapons.js. */
enum class Weapon(val damage: Int, val minIntervalMs: Long) {
    PISTOL(34, 220), RIFLE(15, 105), SNIPER(130, 1200);

    companion object {
        fun of(s: String) = entries.firstOrNull { it.name.equals(s, true) }
    }
}

/**
 * The whole game, as one authoritative state machine. Not thread safe: [GameServer] calls it from one thread.
 * [send] delivers a message to one connection.
 */
class Room(
    private val now: () -> Long,
    private val practice: Boolean = false,
    private val send: (conn: String, msg: JSONObject) -> Unit,
) {
    class Player(val id: String, val key: String, var name: String, val color: Int, val bot: Boolean = false) {
        var conn: String? = null
        var team = 0
        var weapon = Weapon.RIFLE
        var hp = MAX_HP
        var alive = true
        var kills = 0
        var deaths = 0
        var livesLeft = 0
        var respawnAt = 0L
        var safeUntil = 0L
        var offlineAt = 0L
        val looks = ArrayList<DoubleArray>()
        val lastShot = HashMap<Weapon, Long>()
        var lastTarget: String? = null
        var lastTargetAt = 0L
    }

    enum class Phase { LOBBY, COUNTDOWN, PLAY, END }

    val players = LinkedHashMap<String, Player>()
    var phase = Phase.LOBBY; private set
    var teams = false; private set
    var minutes = 5; private set
    var lives = 0; private set // 0 = unlimited
    private var phaseEndsAt = 0L
    private var hostId: String? = null
    private var winner: JSONObject? = null
    private var nextId = 1

    init {
        if (practice) {
            players["bot"] = Player("bot", "", "מטרה", 7, bot = true)
        }
    }

    // ---- connections ----

    fun disconnect(conn: String) {
        val p = byConn(conn) ?: return
        p.conn = null
        p.offlineAt = now()
        broadcastState()
    }

    fun receive(conn: String, isHost: Boolean, m: JSONObject) {
        val type = m.optString("t")
        if (type == "hello") return hello(conn, isHost, m)
        val p = byConn(conn) ?: return
        when (type) {
            "ping" -> send(conn, msg("pong").put("c", m.opt("c")))
            "set" -> set(p, m)
            "look" -> look(p, m)
            "clearLook" -> if (phase == Phase.LOBBY) { players[m.optString("of")]?.looks?.clear(); broadcastState() }
            "shot" -> shot(p, m)
            "leave" -> { players.remove(p.id); checkLastStanding(); broadcastState() }
            "cfg" -> if (p.id == hostId && phase == Phase.LOBBY) config(m)
            "start" -> if (p.id == hostId && (phase == Phase.LOBBY || phase == Phase.END)) start(p)
            "end" -> if (p.id == hostId && (phase == Phase.PLAY || phase == Phase.COUNTDOWN)) finish()
            "lobby" -> if (p.id == hostId && phase == Phase.END) toLobby()
        }
    }

    private fun hello(conn: String, isHost: Boolean, m: JSONObject) {
        val key = m.optString("key").take(64)
        val name = cleanName(m.optString("name"))
        // The same phone coming back after a drop keeps its place and score.
        var p = players.values.firstOrNull { !it.bot && key.isNotEmpty() && it.key == key }
        if (p == null) {
            if (players.size >= MAX_PLAYERS) {
                return send(conn, msg("refused").put("why", "המשחק מלא (עד $MAX_PLAYERS שחקנים)"))
            }
            val color = (0 until MAX_PLAYERS).first { c -> players.values.none { it.color == c } }
            p = Player("p${nextId++}", key, name, color)
            p.team = if (players.values.count { it.team == 0 } > players.values.count { it.team == 1 }) 1 else 0
            p.livesLeft = lives
            // Joining a round where lives are limited: watch until the next one.
            if (phase == Phase.PLAY && lives > 0) { p.alive = false; p.hp = 0; p.livesLeft = 0 }
            p.safeUntil = now() + SAFE_MS
            players[p.id] = p
        }
        p.name = uniqueName(name, p.id)
        p.conn = conn
        if (isHost) hostId = p.id
        send(conn, msg("welcome").put("id", p.id).put("host", p.id == hostId))
        broadcastState()
    }

    private fun set(p: Player, m: JSONObject) {
        if (m.has("name") && phase == Phase.LOBBY) p.name = uniqueName(cleanName(m.optString("name")), p.id)
        if (m.has("team") && phase == Phase.LOBBY) p.team = m.optInt("team").coerceIn(0, 1)
        Weapon.of(m.optString("weapon"))?.let { p.weapon = it }
        broadcastState()
    }

    private fun config(m: JSONObject) {
        if (m.has("teams")) teams = m.optBoolean("teams")
        if (m.has("minutes")) minutes = m.optInt("minutes", 5).coerceIn(1, 30)
        if (m.has("lives")) lives = m.optInt("lives").coerceIn(0, 10)
        broadcastState()
    }

    // ---- telling players apart ----

    private fun look(by: Player, m: JSONObject) {
        if (phase != Phase.LOBBY) return
        val of = players[m.optString("of")] ?: return
        if (of.id == by.id) return
        val sig = signature(m.optJSONArray("sig")) ?: return
        if (of.looks.size >= MAX_LOOKS) of.looks.removeAt(0)
        of.looks.add(sig)
        broadcastState()
    }

    private fun similarPairs(): List<Pair<Player, Player>> {
        val seen = players.values.filter { it.looks.isNotEmpty() }
        return seen.flatMapIndexed { i, a -> seen.drop(i + 1).map { a to it } }
            .filter { (a, b) -> !(teams && a.team == b.team) }
            .filter { (a, b) -> a.looks.minOf { l -> distance(l, b.looks) } < SIMILAR }
    }

    /** Colours only matter once a shot could land on more than one person. */
    private fun needsLooks() = players.size > 2

    private sealed interface Found {
        class Hit(val p: Player) : Found
        object Unknown : Found
        class NoDamage(val p: Player, val why: String) : Found
    }

    private fun identify(by: Player, sig: DoubleArray?): Found {
        val others = players.values.filter { it.id != by.id }
        fun verdict(p: Player): Found = when {
            teams && !practice && p.team == by.team -> Found.NoDamage(p, "friend")
            !p.alive -> Found.NoDamage(p, "down")
            p.safeUntil > now() -> Found.NoDamage(p, "safe")
            else -> Found.Hit(p)
        }
        if (others.isEmpty()) return Found.Unknown
        if (others.size == 1) return verdict(others[0])
        if (sig != null) {
            val best = others.filter { it.looks.isNotEmpty() }.minByOrNull { distance(sig, it.looks) }
            if (best != null) {
                val d = distance(sig, best.looks)
                val unscanned = others.filter { it.looks.isEmpty() }
                if (d < STRANGER) return verdict(best)
                // Looks like nobody we know; if exactly one player was never scanned, it is them.
                if (unscanned.size == 1) return verdict(unscanned[0])
                return Found.Unknown
            }
        }
        // Only a head is showing. Whoever this phone was just shooting at is still behind that sofa.
        val last = by.lastTarget?.let { players[it] }
        if (last != null && now() - by.lastTargetAt < REMEMBER_MS) return verdict(last)
        val enemies = others.filter { it.alive && !(teams && it.team == by.team) }
        // With one living enemy it can only be them, unless a team mate could be standing there.
        if (enemies.size == 1 && others.none { it.alive && it.id != enemies[0].id }) return verdict(enemies[0])
        return Found.Unknown
    }

    // ---- shooting ----

    private fun shot(by: Player, m: JSONObject) {
        if (phase != Phase.PLAY || !by.alive) return
        val w = Weapon.of(m.optString("weapon")) ?: return
        val t = now()
        // Network jitter can bunch shots together, so allow some slack, but not a faster gun.
        by.lastShot[w]?.let { if (t - it < w.minIntervalMs * 6 / 10) return }
        by.lastShot[w] = t
        by.safeUntil = 0
        val conn = by.conn ?: return
        val sig = signature(m.optJSONArray("sig"))
        when (val f = identify(by, sig)) {
            is Found.Unknown -> send(conn, msg("unknown"))
            is Found.NoDamage -> send(conn, msg("blocked").put("name", f.p.name).put("why", f.why))
            is Found.Hit -> {
                val part = m.optString("part")
                val dmg = when (part) {
                    "head" -> w.damage * 2
                    "limb" -> w.damage * 6 / 10
                    else -> w.damage
                }
                if (sig != null) { by.lastTarget = f.p.id; by.lastTargetAt = t }
                hit(by, f.p, dmg, part)
            }
        }
    }

    private fun hit(by: Player, to: Player, dmg: Int, part: String) {
        to.hp = max(0, to.hp - dmg)
        by.conn?.let { send(it, msg("hit").put("to", to.id).put("name", to.name).put("dmg", dmg).put("part", part).put("hp", to.hp)) }
        to.conn?.let { send(it, msg("hurt").put("by", by.name).put("dmg", dmg).put("hp", to.hp)) }
        if (to.hp > 0) return
        by.kills++
        to.deaths++
        to.alive = false
        if (lives > 0) to.livesLeft--
        to.respawnAt = if (lives > 0 && to.livesLeft <= 0) 0 else now() + if (to.bot) 2000 else RESPAWN_MS
        all(msg("kill").put("by", by.id).put("byName", by.name).put("to", to.id).put("toName", to.name).put("part", part))
        checkLastStanding()
        broadcastState()
    }

    // ---- phases ----

    private fun start(p: Player) {
        val here = players.values.filter { it.bot || it.conn != null }
        val why = when {
            here.size < 2 -> "צריך לפחות עוד טלפון אחד מחובר"
            teams && !practice && here.map { it.team }.distinct().size < 2 -> "כל השחקנים באותה קבוצה"
            needsLooks() && here.any { it.looks.isEmpty() } ->
                "צריך לסרוק קודם את " + here.filter { it.looks.isEmpty() }.joinToString(", ") { it.name }
            else -> null
        }
        if (why != null) { p.conn?.let { send(it, msg("refused").put("why", why)) }; return }
        players.values.removeAll { !it.bot && it.conn == null }
        for (q in players.values) {
            q.hp = MAX_HP; q.alive = true; q.kills = 0; q.deaths = 0; q.livesLeft = lives
            q.safeUntil = 0; q.lastTarget = null; q.lastShot.clear()
        }
        winner = null
        phase = Phase.COUNTDOWN
        phaseEndsAt = now() + if (practice) 3000 else COUNTDOWN_MS
        broadcastState()
    }

    private fun finish() {
        phase = Phase.END
        val w = JSONObject()
        if (teams && !practice) {
            val a = score(0); val b = score(1)
            w.put("team", if (a == b) -1 else if (a > b) 0 else 1)
        } else {
            val top = ranking().filter { !it.bot }
            val tie = top.size > 1 && standing(top[0]) == standing(top[1])
            w.put("id", if (tie || top.isEmpty()) "" else top[0].id)
        }
        winner = w
        broadcastState()
    }

    private fun toLobby() { phase = Phase.LOBBY; winner = null; broadcastState() }

    /** With limited lives, survivors come first. Otherwise kills, then fewer deaths. */
    private fun standing(p: Player) = Triple(if (lives > 0) p.livesLeft.coerceAtLeast(0) else 0, p.kills, -p.deaths)
    private fun ranking() = players.values.sortedWith(
        compareByDescending<Player> { standing(it).first }.thenByDescending { it.kills }.thenBy { it.deaths })

    private fun score(team: Int): Int {
        val t = players.values.filter { it.team == team }
        return if (lives > 0) t.sumOf { it.livesLeft.coerceAtLeast(0) } else t.sumOf { it.kills }
    }

    private fun checkLastStanding() {
        if (phase != Phase.PLAY || practice) return
        if (players.size < 2) return finish()
        if (lives == 0) return
        val left = players.values.filter { it.livesLeft > 0 }
        if (if (teams) left.map { it.team }.distinct().size < 2 else left.size < 2) finish()
    }

    fun tick() {
        val t = now()
        var changed = false
        if (phase == Phase.COUNTDOWN && t >= phaseEndsAt) {
            phase = Phase.PLAY
            phaseEndsAt = t + minutes * 60_000L
            changed = true
        } else if (phase == Phase.PLAY && t >= phaseEndsAt) return finish()
        if (phase == Phase.PLAY) for (p in players.values) {
            if (!p.alive && p.respawnAt in 1..t) {
                p.alive = true; p.hp = MAX_HP; p.respawnAt = 0
                p.safeUntil = if (p.bot) 0 else t + SAFE_MS
                changed = true
            }
        }
        if (phase == Phase.LOBBY && players.values.removeAll { !it.bot && it.conn == null && t - it.offlineAt > 8000 }) changed = true
        if (changed) broadcastState()
    }

    // ---- messages ----

    private fun broadcastState() = all(state())

    fun state(): JSONObject {
        val t = now()
        val list = JSONArray()
        for (p in ranking()) list.put(
            JSONObject().put("id", p.id).put("name", p.name).put("color", p.color).put("team", p.team)
                .put("weapon", p.weapon.name.lowercase()).put("hp", p.hp).put("alive", p.alive)
                .put("kills", p.kills).put("deaths", p.deaths).put("lives", p.livesLeft)
                .put("online", p.bot || p.conn != null).put("looks", p.looks.size).put("bot", p.bot)
                .put("back", if (p.respawnAt > 0) max(0, p.respawnAt - t) else 0)
                .put("safe", max(0, p.safeUntil - t)))
        val similar = JSONArray()
        if (phase == Phase.LOBBY) similarPairs().forEach { (a, b) -> similar.put(JSONArray().put(a.name).put(b.name)) }
        return msg("state").put("phase", phase.name.lowercase()).put("players", list).put("host", hostId ?: "")
            .put("left", if (phase == Phase.PLAY || phase == Phase.COUNTDOWN) max(0, phaseEndsAt - t) else 0)
            .put("teams", teams && !practice).put("minutes", minutes).put("lives", lives)
            .put("score", JSONArray().put(score(0)).put(score(1)))
            .put("practice", practice).put("maxHp", MAX_HP).put("needLooks", needsLooks()).put("similar", similar)
            .put("winner", winner ?: JSONObject())
    }

    private fun all(m: JSONObject) = players.values.toList().forEach { p -> p.conn?.let { send(it, m) } }
    private fun byConn(conn: String) = players.values.firstOrNull { it.conn == conn }
    private fun cleanName(s: String) = s.filter { !it.isISOControl() }.trim().take(14).ifEmpty { "שחקן" }
    private fun uniqueName(name: String, id: String): String {
        val taken = players.values.filter { it.id != id }.map { it.name }.toSet()
        return if (name !in taken) name else (2..99).map { "$name $it" }.first { it !in taken }
    }

    companion object {
        const val MAX_HP = 300
        const val MAX_PLAYERS = 8
        const val MAX_LOOKS = 6
        const val COUNTDOWN_MS = 10_000L
        const val RESPAWN_MS = 6000L
        const val SAFE_MS = 3000L
        const val REMEMBER_MS = 6000L
        const val SIG = 28
        /** Below this, two shirts are too alike to tell apart. Above [STRANGER], it is not that player. */
        const val SIMILAR = 0.32
        const val STRANGER = 0.75

        fun msg(t: String): JSONObject = JSONObject().put("t", t)

        fun signature(a: JSONArray?): DoubleArray? {
            if (a == null || a.length() != SIG) return null
            val v = DoubleArray(SIG) { a.optDouble(it, 0.0).let { x -> if (x.isFinite()) max(0.0, x) else 0.0 } }
            val sum = v.sum()
            return if (sum <= 0) null else DoubleArray(SIG) { v[it] / sum }
        }

        /** Hellinger distance to the closest known look: 0 is identical, 1 shares no colour. */
        fun distance(s: DoubleArray, looks: List<DoubleArray>) = looks.minOf { l ->
            sqrt(max(0.0, 1 - min(1.0, l.indices.sumOf { sqrt(l[it] * s[it]) })))
        }
    }
}
