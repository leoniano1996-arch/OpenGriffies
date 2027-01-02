package website.ctrlaltorion.opengriffies

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NearbyMapDataTest {
    private val now = 1_793_274_000_000L

    private val sniffiesFeed = """
    {
      "nearbyVisitors": { "visitors": [
        { "_id": "65a0000000000000000000a1", "distance": 0.4,
          "data": { "isBroadcasting": true, "connectUpdateTime": 1793273900000,
            "location": { "type": "Point", "coordinates": [-111.891, 40.761] },
            "profile": { "blurb": "Coffee later?", "extended": { "stats": { "age": 29 } },
              "images": [ { "path": "abc-thumb.jpg", "classification": "SFW", "isPrimary": true } ] } } },
        { "_id": "65a0000000000000000000a2", "distance": 1.1,
          "data": { "location": { "type": "Point", "coordinates": [-111.88, 40.75] },
            "profile": { "extended": { "stats": { "age": 35 } } } } },
        { "_id": "65a0000000000000000000a3",
          "data": { "isBroadcasting": false, "location": { "type": "Point", "coordinates": [-111.87, 40.74] }, "profile": {} } },
        { "_id": "65a0000000000000000000a4",
          "data": { "isHidden": true, "location": { "type": "Point", "coordinates": [-111.86, 40.73] }, "profile": {} } },
        { "_id": "65a0000000000000000000a5", "distance": 2.0, "data": { "profile": {} } }
      ] },
      "places": { "places": [
        { "_id": "65b0000000000000000000b1", "distance": 0.8,
          "data": { "name": "City Park", "location": { "type": "Point", "coordinates": [-111.9, 40.77] } } },
        { "_id": "65b0000000000000000000b2", "data": { "name": "No position" } }
      ], "activeVisits": [ { "placeId": "65b0000000000000000000b1", "userId": "x" } ] },
      "groups": [
        { "_id": "65c0000000000000000000c1", "detailsPublic": { "name": "Friday meetup", "description": "Drinks",
          "coordinates": [-111.85, 40.72], "end": 1993274000000 }, "attendees": [ { "_id": "a" }, { "_id": "b" } ] },
        { "_id": "65c0000000000000000000c2", "isCanceled": true, "detailsPublic": { "name": "Canceled", "coordinates": [-111.85, 40.72] } }
      ]
    }
    """

    private val rightNowFeed = """
    { "items": [
      { "type": "right_now_post_v3", "data": { "id": 250, "profileId": 858, "displayName": "Ada",
        "media": [ { "type": "image_v1", "data": { "thumbnailUrl": "https://cdns.grindr.com/images/thumb/480x480/abc", "mediaId": 31 } } ],
        "onlineUntil": 1793274240000, "text": "Here for coffee", "distance": 781, "hosting": false,
        "posted": 1793273414675, "expiration": 1793277014675, "lat": 52.5, "lon": 13.4 } },
      { "type": "locked_post_v1", "data": { "id": 251, "profileId": 859, "media": [], "distance": 900, "hosting": true,
        "posted": 1793273000000, "expiration": 1793276600000 } },
      { "type": "discreet_right_now_post_v1", "data": { "id": 253, "text": "Discreet", "lat": 52.53, "lon": 13.39,
        "hosting": false, "posted": 1793273000000, "expiration": 1793276600000,
        "profileFields": { "age": 28 } } },
      { "type": "right_now_post_v3", "data": { "id": 254, "profileId": 860, "text": "Old", "lat": 52.1, "lon": 13.1,
        "hosting": false, "posted": 1793200000000, "expiration": 1793203600000 } },
      { "type": "upsell_insert_v1", "data": {} }
    ], "viewerCount": 12 }
    """

    @Test
    fun sniffiesProfilesUseTheMapCoordinatesAndSkipHiddenOnes() {
        val pins = NearbyMapParser.sniffiesProfiles(JSONObject(sniffiesFeed), "s1")
        assertEquals(listOf("65a0000000000000000000a1", "65a0000000000000000000a2"), pins.map { it.id })
        val first = pins[0]
        assertEquals(40.761, first.lat, 1e-9)
        assertEquals(-111.891, first.lng, 1e-9)
        assertEquals(29, first.age)
        assertEquals("Coffee later?", first.headline)
        assertEquals(0.4, first.distanceMiles!!, 1e-9)
        assertEquals("s1", first.accountKey)
        assertTrue(first.photo.first().startsWith("https://profile.sniffiesassets.com/65a0000000000000000000a1/"))
        assertEquals(MapLayer.sniffies, first.layer)
    }

    @Test
    fun sniffiesPlacesAndGroupsUseTheirOwnCoordinates() {
        val feed = JSONObject(sniffiesFeed)
        val places = NearbyMapParser.sniffiesPlaces(feed, LatLng(40.76, -111.89))
        assertEquals(1, places.size)
        assertEquals("City Park", places[0].name)
        assertEquals(40.77, places[0].lat, 1e-9)
        assertEquals(-111.9, places[0].lng, 1e-9)
        assertEquals("1", places[0].detail)
        assertEquals(40.77, places[0].place!!.latitude!!, 1e-9)
        val groups = NearbyMapParser.sniffiesGroups(feed, LatLng(40.76, -111.89), now)
        assertEquals(1, groups.size)
        assertEquals(MapPinKind.group, groups[0].kind)
        assertEquals(40.72, groups[0].lat, 1e-9)
        assertEquals("2", groups[0].detail)
    }

    @Test
    fun rightNowPostsKeepOnlyPostsWithAMapPosition() {
        val pins = NearbyMapParser.rightNowPosts(JSONObject(rightNowFeed), now)
        assertEquals(listOf("858", "post:253"), pins.map { it.id })
        val ada = pins[0]
        assertEquals(52.5, ada.lat, 1e-9)
        assertEquals(13.4, ada.lng, 1e-9)
        assertEquals("Ada", ada.name)
        assertEquals("Here for coffee", ada.rightNowText)
        assertEquals(0.5, ada.distanceMiles!!, 1e-9)
        assertEquals(true, ada.online)
        assertEquals("https://cdns.grindr.com/images/thumb/480x480/abc", ada.photo.first())
        assertEquals(MapLayer.rightNow, ada.layer)
    }

    @Test
    fun dedupeKeepsOnePinPerServiceAndProfileAcrossAccountsAndRefreshes() {
        val a = NearbyMapParser.sniffiesProfiles(JSONObject(sniffiesFeed), "s1")
        val b = NearbyMapParser.sniffiesProfiles(JSONObject(sniffiesFeed), "s2")
        val rn = NearbyMapParser.rightNowPosts(JSONObject(rightNowFeed), now)
        val merged = NearbyMapMerge.merge(a + b + a + rn + rn)
        assertEquals(4, merged.size)
        assertEquals("s1", merged.first { it.id == "65a0000000000000000000a1" }.accountKey)
        assertEquals(1, merged.count { it.key == "grindr:858" })
    }

    @Test
    fun rightNowPostMergesWithTheSameGrindrProfileButNeverAcrossServices() {
        val rn = NearbyMapParser.rightNowPosts(JSONObject(rightNowFeed), now)
        val sniffies = NearbyMapParser.sniffiesProfiles(JSONObject(sniffiesFeed), "s1")
        // Grindr profile 858 is also in the Nearby grid (cards carry no map position).
        val card = Card(id = "g:858", source = Source.grindr, name = "Ada G", age = 31, photo = listOf("https://cdns.grindr.com/images/thumb/320x320/p"))
        val merged = NearbyMapMerge.merge(rn + sniffies, listOf(card))
        val ada = merged.filter { it.source == Source.grindr && it.id == "858" }
        assertEquals(1, ada.size)
        assertEquals(52.5, ada[0].lat, 1e-9)
        assertEquals("Here for coffee", ada[0].rightNowText)
        assertEquals(31, ada[0].age)
        assertEquals("Ada", ada[0].name)
        // Sniffies pins stay separate.
        assertEquals(2, merged.count { it.source == Source.sniffies })
        assertFalse(merged.any { it.source == Source.sniffies && it.rightNow })
    }

    @Test
    fun refreshGateLimitsAndBacksOff() {
        val gate = MapRefreshGate(minGapMs = 45_000)
        assertTrue(gate.allowed(1_000))
        gate.started(1_000)
        assertFalse(gate.allowed(20_000))
        assertTrue(gate.allowed(20_000, manual = true))
        assertTrue(gate.allowed(50_000))
        gate.failed(50_000)
        assertFalse(gate.allowed(70_000))
        assertTrue(gate.allowed(80_000))
        gate.succeeded()
        assertEquals(0, gate.failures)
    }

    @Test
    fun panBeyondLoadedAreaIsDetected() {
        val loaded = LatLng(40.76, -111.89)
        assertFalse(mapMovedBeyond(loaded, 20.0, LatLng(40.77, -111.89), 3.0))
        assertTrue(mapMovedBeyond(loaded, 20.0, LatLng(41.0, -111.89), 3.0))
        assertTrue(mapMovedBeyond(null, 20.0, loaded, 3.0))
    }
}
