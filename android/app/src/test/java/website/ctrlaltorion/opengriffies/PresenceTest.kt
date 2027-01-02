package website.ctrlaltorion.opengriffies

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PresenceTest {
    private val now = Instant.parse("2027-01-01T20:00:00Z").toEpochMilli()
    private val minute = 60_000L
    private val es = Locale("es", "ES")
    private fun json(vararg pairs: Pair<String, Any?>): JSONObject =
        JSONObject().apply { for ((k, v) in pairs) put(k, v ?: JSONObject.NULL) }
    private fun iso(ms: Long) = Instant.ofEpochMilli(ms).toString()

    @Test fun grindrNearbyReadsLastOnlineAndDistance() {
        val p = PresenceParser.grindr(
            json("profileId" to 123, "displayName" to "Alex", "onlineUntil" to now + 600_000,
                "lastOnline" to now - minute, "distanceMeters" to 1609.344),
            PresenceSource.grid, now = now,
        )
        assertEquals(true, p.online)
        assertEquals(now - minute, p.lastSeen)
        assertEquals(DistanceState.visible, p.distanceState)
        assertEquals(1.0, p.distanceMiles!!, 0.001)
        val r = PresenceRecord().merge(p, now)
        assertEquals("En línea", PresenceText.status(r, now, es))
        assertEquals("Online", PresenceText.status(r, now, Locale.US))
        assertFalse(r.isOnline(now + 601_000))
    }

    @Test fun grindrProfileReadsSeen() {
        val p = PresenceParser.grindr(
            json("profileId" to "123", "onlineUntil" to null, "seen" to now - 5 * minute,
                "distance" to 3218.688, "showDistance" to true),
            PresenceSource.detail, now = now,
        )
        assertEquals(false, p.online)
        assertEquals(now - 5 * minute, p.lastSeen)
        val r = PresenceRecord().merge(p, now)
        assertEquals("hace 5 min", PresenceText.status(r, now, es))
        assertEquals("5 min ago", PresenceText.status(r, now, Locale.US))
        assertEquals("Última conexión: hace 5 min", PresenceText.status(r, now, es, detailed = true))
    }

    @Test fun grindrInboxSupportsBritishDistanceAndConversationStatus() {
        val participant = json("profileId" to 123, "lastOnline" to (now - 2 * minute) / 1000, "distanceMetres" to 804.672)
        val p = PresenceParser.grindr(participant, PresenceSource.partial,
            wrapper = json("onlineUntil" to now + 60_000), now = now)
        assertEquals(true, p.online)
        assertEquals(now - 2 * minute, p.lastSeen)
        assertEquals(0.5, p.distanceMiles!!, 0.001)
    }

    @Test fun sniffiesUsesWebsiteConnectionRuleEvenWhenHeartbeatIsOlder() {
        val visitor = json("_id" to "0123456789abcdef01234567", "distance" to 1.2,
            "data" to json("connectUpdateTime" to iso(now - 20 * minute),
                "disconnectTime" to iso(now - 120 * minute), "profile" to json()))
        val p = PresenceParser.sniffies(visitor, PresenceSource.grid)
        assertEquals(true, p.online)
        assertEquals(now - 20 * minute, p.lastSeen)
        assertEquals(1.2, p.distanceMiles!!, 0.001)
        assertTrue(SniffiesClient.online(visitor.getJSONObject("data")))
    }

    @Test fun sniffiesDisconnectedProfileShowsLastSeen() {
        val response = json("_id" to "0123456789abcdef01234567",
            "data" to json("connectUpdateTime" to iso(now - 30 * minute),
                "disconnectTime" to iso(now - 5 * minute)))
        val p = PresenceParser.sniffies(response, PresenceSource.detail)
        assertEquals(false, p.online)
        assertEquals(now - 5 * minute, p.lastSeen)
        assertEquals(DistanceState.unknown, p.distanceState)
        assertEquals("hace 5 min", PresenceText.status(PresenceRecord().merge(p, now), now, es))
    }

    @Test fun sniffiesAcceptsWrappedAndAlternativeFields() {
        val wrapped = json("user" to json("_id" to "0123456789abcdef01234567",
            "isOnline" to true, "lastActive" to now / 1000), "distanceInMiles" to 2)
        val p = PresenceParser.sniffies(wrapped, PresenceSource.grid)
        assertEquals(true, p.online)
        assertEquals(now, p.lastSeen)
        assertEquals(2.0, p.distanceMiles!!, 0.001)

        val offline = PresenceParser.sniffies(json("onlineStatus" to "offline", "lastSeen" to iso(now - 120 * minute)))
        assertEquals(false, offline.online)
        assertEquals("hace 2 h", PresenceText.status(PresenceRecord().merge(offline, now), now, es))
    }

    @Test fun timestampsAcceptSecondsMillisecondsAndIso() {
        assertEquals(now, PresenceParser.time(now))
        assertEquals(now, PresenceParser.time(now / 1000))
        assertEquals(now, PresenceParser.time(now.toString()))
        assertEquals(now, PresenceParser.time(iso(now)))
        assertEquals(now, PresenceParser.time("2027-01-01T13:00:00-07:00"))
        assertEquals(now, PresenceParser.time("2027-01-01T20:00:00"))
        assertNull(PresenceParser.time(null))
        assertNull(PresenceParser.time(JSONObject.NULL))
        assertNull(PresenceParser.time(0))
        assertNull(PresenceParser.time(-1))
        assertNull(PresenceParser.time(true))
        assertNull(PresenceParser.time("not a date"))
        assertNull(PresenceParser.time(Double.NaN))
    }

    @Test fun missingDataDoesNotInventStatus() {
        val g = PresenceParser.grindr(json("profileId" to 123), PresenceSource.partial, now = now)
        val s = PresenceParser.sniffies(json("data" to json()), PresenceSource.partial)
        assertFalse(g.hasStatus)
        assertFalse(s.hasStatus)
        val r = PresenceRecord().merge(g, now)
        assertNull(PresenceText.status(r, now, es))
        assertEquals("Estado no disponible", PresenceText.status(r, now, es, detailed = true))
        assertEquals("Distancia oculta", PresenceText.distance(r, now, es))
        assertEquals("Distance hidden", PresenceText.distance(r, now, Locale.US))
    }

    @Test fun hiddenDistanceKeepsOnlyPreviouslyReceivedDistanceWithAge() {
        val visible = PresenceParser.grindr(json("distanceMeters" to 2000.0, "lastOnline" to now), PresenceSource.grid, now = now)
        val first = PresenceRecord().merge(visible, now - 180 * minute)
        val hidden = PresenceParser.grindr(
            json("showDistance" to false, "distance" to 100.0, "latitude" to 40.0, "longitude" to -111.0,
                "seen" to now - minute),
            PresenceSource.detail, now = now,
        )
        assertEquals(DistanceState.hidden, hidden.distanceState)
        assertNull(hidden.distanceMiles)
        val merged = first.merge(hidden, now)
        assertEquals(DistanceState.hidden, merged.distanceState)
        assertEquals(now - 180 * minute, merged.distanceAt)
        assertEquals("~1,9 km · visto hace 3 h", PresenceText.distance(merged, now, es))
        assertEquals("~1.2 mi · seen 3 h ago", PresenceText.distance(merged, now, Locale.US))

        val neverShared = PresenceRecord().merge(hidden, now)
        assertNull(neverShared.distanceMiles)
        assertEquals("Distancia oculta", PresenceText.distance(neverShared, now, es))

        val restored = JSONObject(merged.distanceJson()!!.toString()).let { PresenceRecord.restore(it) }
        assertEquals(DistanceState.hidden, restored.distanceState)
        assertEquals(merged.distanceAt, restored.distanceAt)
        assertFalse(restored.isOnline(now))
    }

    @Test fun sniffiesHiddenDistanceIsNotCalculatedFromCoordinates() {
        val node = json("distance" to 3.0, "data" to json(
            "isBroadcasting" to false,
            "connectUpdateTime" to iso(now),
            "location" to json("coordinates" to org.json.JSONArray(listOf(-111.0, 40.0)))))
        val p = PresenceParser.sniffies(node, PresenceSource.grid)
        assertEquals(DistanceState.hidden, p.distanceState)
        assertNull(p.distanceMiles)
        assertEquals(true, p.online)

        val noDistance = PresenceParser.sniffies(
            json("distance" to null, "data" to json("location" to json("lat" to 40.0, "lng" to -111.0))),
            PresenceSource.grid)
        assertEquals(DistanceState.hidden, noDistance.distanceState)
        assertNull(noDistance.distanceMiles)
    }

    @Test fun partialChatDataDoesNotEraseNearbyStatusOrDistance() {
        val nearby = PresenceRecord().merge(
            Presence(online = true, lastSeen = now, distanceState = DistanceState.visible, distanceMiles = 1.0), now)
        val partial = PresenceParser.grindr(json("profileId" to 1), PresenceSource.partial, now = now)
        assertEquals(nearby, nearby.merge(partial, now + minute))
    }

    @Test fun localizedRelativeTimes() {
        assertEquals("ahora", PresenceText.ago(now + 10_000, now, es))
        assertEquals("just now", PresenceText.ago(now, now, Locale.US))
        assertEquals("hace 1 día", PresenceText.ago(now - 24 * 60 * minute, now, es))
        assertEquals("3 days ago", PresenceText.ago(now - 3 * 24 * 60 * minute, now, Locale.US))
    }
}
