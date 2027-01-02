package website.ctrlaltorion.opengriffies

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CommunitySortTest {
    private fun post(i: Int, at: Long?) = CommunityPost(
        id = "p" + i, author = "a" + i, mine = false, body = "", image = emptyList(),
        at = at, deleted = false, photo = emptyList(), age = null, online = false,
    )

    @Test
    fun sortingAndPersistence() {
        val posts = listOf(post(1, 100L), post(2, 300L), post(3, 200L), post(4, null))
        val cards = mapOf(
            "p1" to Card(id = "a1", source = Source.sniffies, distanceMiles = 3.0, online = true),
            "p2" to Card(id = "a2", source = Source.sniffies, distanceMiles = null),
            "p3" to Card(id = "a3", source = Source.sniffies, distanceMiles = 1.0),
            "p4" to Card(id = "a4", source = Source.sniffies, distanceMiles = null, online = true),
        )
        fun order(sort: CommunitySort) = CommunitySort.sorted(posts, sort) { cards.getValue(it.id) }.map { it.id }
        org.junit.Assert.assertEquals(listOf("p2", "p3", "p1", "p4"), order(CommunitySort.newest))
        org.junit.Assert.assertEquals(listOf("p1", "p3", "p2", "p4"), order(CommunitySort.oldest))
        org.junit.Assert.assertEquals(listOf("p3", "p1", "p2", "p4"), order(CommunitySort.nearest))
        org.junit.Assert.assertEquals(listOf("p1", "p4", "p2", "p3"), order(CommunitySort.online))
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        context.getSharedPreferences("community_preferences", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        org.junit.Assert.assertEquals(CommunitySort.newest, CommunitySort.load(context))
        for (sort in CommunitySort.entries) {
            CommunitySort.save(context, sort)
            org.junit.Assert.assertEquals(sort, CommunitySort.load(context))
        }
        context.getSharedPreferences("community_preferences", android.content.Context.MODE_PRIVATE).edit().clear().commit()
    }
}
