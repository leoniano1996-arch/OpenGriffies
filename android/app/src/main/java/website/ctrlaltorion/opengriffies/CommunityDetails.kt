package website.ctrlaltorion.opengriffies

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

internal enum class CommunitySort(val label: Int) {
    newest(R.string.community_sort_newest),
    oldest(R.string.community_sort_oldest),
    nearest(R.string.community_sort_nearest),
    online(R.string.community_sort_online);

    companion object {
        private const val PREFS = "community_preferences"
        private const val KEY = "sort"

        fun load(context: Context): CommunitySort {
            val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            return entries.firstOrNull { it.name == saved } ?: newest
        }

        fun save(context: Context, sort: CommunitySort) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, sort.name).apply()
        }

        fun sorted(posts: List<CommunityPost>, sort: CommunitySort, author: (CommunityPost) -> Card): List<CommunityPost> {
            val newestFirst = compareByDescending<CommunityPost> { it.at ?: Long.MIN_VALUE }
            return when (sort) {
                newest -> posts.sortedWith(newestFirst)
                oldest -> posts.sortedWith(compareBy<CommunityPost> { it.at ?: Long.MAX_VALUE })
                nearest -> {
                    val distances = HashMap<String, Double?>()
                    for (post in posts) if (!distances.containsKey(post.id)) distances[post.id] = author(post).distanceMiles
                    posts.sortedWith(
                        compareBy<CommunityPost> { distances[it.id] == null }
                            .thenBy { distances[it.id] ?: Double.MAX_VALUE }
                            .then(newestFirst),
                    )
                }
                online -> {
                    val on = posts.associate { it.id to author(it).online }
                    posts.sortedWith(compareByDescending<CommunityPost> { on[it.id] == true }.then(newestFirst))
                }
            }
        }
    }
}

@Composable
internal fun CommunitySortButton(current: CommunitySort, onPick: (CommunitySort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(44.dp)) {
            SymIcon(
                R.drawable.sym_swap_vert,
                contentDescription = stringResource(R.string.community_sort),
                tint = CB.text,
                modifier = Modifier.size(20.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            CommunitySort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(stringResource(option.label)) },
                    trailingIcon = if (option == current) {
                        { SymIcon(R.drawable.sym_check, contentDescription = null, tint = CB.blue) }
                    } else null,
                    onClick = {
                        open = false
                        onPick(option)
                    },
                )
            }
        }
    }
}

internal object CommunityDetails {
    fun debug(context: Context): Boolean =
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    /** Field paths only; never log profile values, identifiers, cookies or message text. */
    fun fields(entries: Collection<JSONObject>): Set<String> {
        val out = sortedSetOf<String>()
        fun walk(value: Any?, path: String, depth: Int) {
            if (depth > 5 || out.size >= 150) return
            when (value) {
                is JSONObject -> for (key in value.keys()) {
                    val safe = if (Regex("[A-Za-z_][A-Za-z0-9_]{0,40}").matches(key)) key else "*"
                    val next = if (path.isEmpty()) safe else path + "." + safe
                    out.add(next)
                    walk(value.opt(key), next, depth + 1)
                }
                is JSONArray -> if (value.length() > 0) walk(value.opt(0), path + "[]", depth + 1)
            }
        }
        for (entry in entries) walk(entry, "", 0)
        return out
    }

    fun logFields(context: Context, source: String, entries: Collection<JSONObject>) {
        if (!debug(context)) return
        val text = fields(entries).joinToString(", ")
        text.chunked(3000).forEach { Log.d("CommunityAuthors", source + " (" + entries.size + "): " + it) }
    }

    private fun values(raw: Any?): List<String> {
        val list: List<Any?> = when (raw) {
            is JSONArray -> (0 until raw.length()).map { raw.opt(it) }
            is JSONObject -> listOf(raw.raw("label") ?: raw.raw("name") ?: raw.raw("value"))
            else -> listOf(raw)
        }
        return list.mapNotNull { item ->
            val value = when (item) {
                is String -> item
                is JSONObject -> item.str("label") ?: item.str("name") ?: item.str("value")
                else -> null
            }?.trim()
            if (value.isNullOrEmpty()) return@mapNotNull null
            val lower = value.lowercase(Locale.US)
            if (lower in listOf("private", "hidden", "none", "unknown", "prefer-not-to-say")) return@mapNotNull null
            SniffiesField.optionLabel(value.replace('_', '-').take(40))
        }.distinct()
    }

    fun spanish(context: Context): Boolean =
        context.resources.configuration.locales[0]?.language != "en"

    fun chips(person: JSONObject): List<String> {
        val profile = person.obj("profile") ?: JSONObject()
        val extended = profile.obj("extended") ?: person.obj("extended") ?: JSONObject()
        val stats = extended.obj("stats") ?: JSONObject()
        val identity = extended.obj("identity") ?: JSONObject()
        val sexuality = extended.obj("sexuality") ?: JSONObject()
        fun first(vararg candidates: Any?): Any? = candidates.firstOrNull { it != null && it != JSONObject.NULL }

        val out = ArrayList<String>()
        JSONValue.bounded(first(stats.raw("heightInCm"), profile.raw("heightInCm")), 120.0, 230.0)?.let {
            out.add(Units.height(it))
        }
        JSONValue.bounded(first(stats.raw("weightInKg"), profile.raw("weightInKg")), 35.0, 250.0)?.let {
            out.add(Units.weight(it))
        }
        out += values(first(stats.raw("body"), stats.raw("bodyType"), profile.raw("bodyType"))).take(1)
        out += values(first(sexuality.raw("attitude"), sexuality.raw("position"), stats.raw("position"), profile.raw("position"))).take(1)
        out += values(first(identity.raw("ethnicity"), stats.raw("ethnicity"), profile.raw("ethnicity"))).take(2)
        for (candidate in listOf(
            sexuality.raw("expression"), profile.raw("tribes"), stats.raw("tribes"),
            profile.raw("tribe"), profile.raw("interests"), stats.raw("interests"),
        )) {
            out += values(candidate).take(3)
        }
        return out.distinctBy { it.lowercase(Locale.US) }.take(10)
    }

    fun fromHarem(saved: HaremProfile): List<String> = saved.stats
        .filter { it.label.lowercase(Locale.US) in setOf("height", "weight", "body", "body type", "attitude", "position", "ethnicity", "expression", "tribes", "interests") }
        .map { it.value.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(10)

    fun fromTraits(t: Traits): List<String> {
        val out = ArrayList<String>()
        t.heightCm?.let { out.add(Units.height(it.toDouble())) }
        t.weightKg?.let { out.add(Units.weight(it)) }
        t.body?.let { out.add(SniffiesField.optionLabel(it)) }
        t.position?.let { out.add(SniffiesField.optionLabel(it)) }
        out += t.tribes.take(3).map { SniffiesField.optionLabel(it) }
        return out.distinct()
    }

    /** Full-profile values fill gaps; privacy decisions from either response remain in force. */
    fun merge(partial: CommunityAuthor, full: CommunityAuthor): CommunityAuthor {
        if (partial.unavailable || full.unavailable) {
            return CommunityAuthor(distanceHidden = true, unavailable = true)
        }
        val hidden = partial.distanceHidden || full.distanceHidden
        return partial.copy(
            name = partial.name.ifBlank { full.name },
            photo = when {
                !full.photoKnown -> partial.photo
                full.photo.isNotEmpty() -> full.photo
                !partial.photoKnown -> emptyList()
                else -> partial.photo
            },
            photoKnown = partial.photoKnown || full.photoKnown,
            age = partial.age ?: full.age,
            distanceMiles = if (hidden) null else partial.distanceMiles ?: full.distanceMiles,
            distanceHidden = hidden,
            online = if (full.statusKnown) full.online else partial.online,
            statusKnown = partial.statusKnown || full.statusKnown,
            lastSeen = full.lastSeen ?: partial.lastSeen,
            blurb = partial.blurb.ifBlank { full.blurb },
            headline = partial.headline.ifBlank { full.headline },
            chips = (partial.chips + full.chips).distinctBy { it.lowercase(Locale.US) }.take(10),
        )
    }

    fun needsFull(author: CommunityAuthor): Boolean =
        !author.unavailable && (
            (author.photo.isEmpty() && !author.photoExplicit) ||
                (author.blurb.isBlank() && author.headline.isBlank()) ||
                author.chips.isEmpty()
            )

    fun status(card: Card, author: CommunityAuthor?, presence: PresenceRecord, locale: Locale): String? {
        if (card.online) return if (locale.language == "en") "Online" else "En línea"
        val last = presence.lastSeen ?: author?.lastSeen
        if (last != null) {
            val ago = PresenceText.ago(last, System.currentTimeMillis(), if (locale.language == "en") Locale.ENGLISH else Locale("es"))
            return if (locale.language == "en") "Last seen " + ago else ago
        }
        if (presence.online == false || author?.statusKnown == true) {
            return if (locale.language == "en") "Offline" else "Desconectado"
        }
        return null
    }
}
