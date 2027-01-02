package website.ctrlaltorion.opengriffies

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun CommunitySectionSwitch(groups: Boolean, onChange: (Boolean) -> Unit) {
    Box(Modifier.fillMaxWidth().background(CB.background).padding(horizontal = 8.dp, vertical = 3.dp)) {
        GroupSegments(
            labels = listOf(stringResource(R.string.groups_feed), stringResource(R.string.groups_title)),
            selected = if (groups) 1 else 0,
            onSelect = { onChange(it == 1) },
        )
    }
}

@Composable
private fun GroupSegments(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier.fillMaxWidth().clip(shape).background(CB.card).border(0.5.dp, CB.line, shape).padding(2.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            Box(
                Modifier.weight(1f).heightIn(min = 32.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (active) CB.blue.copy(alpha = 0.18f) else CB.card)
                    .selectable(selected = active, role = Role.Tab, onClick = { onSelect(index) })
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label, color = if (active) CB.blue else CB.text, fontSize = 13.sp, lineHeight = 16.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
internal fun CommunityGroupsHost(
    model: AppModel,
    onOpenProfile: (Card) -> Unit,
    onOpenPhoto: (List<String>) -> Unit,
    onFeed: () -> Unit,
) {
    val generation = model.sniffiesInboxGeneration
    val account = model.communityAccountKey
    val anonymous = model.anonymousMode
    // Read observable account state so signing in or out rebuilds the view.
    val signins = model.sniffiesEmail
    val storesKey = listOf(generation, account, anonymous, signins, CommunityGroupsStores.grindr(model)?.takeIf { it.signedIn }?.profileId)
    val store = remember(model, storesKey) { CommunityGroupsStores.get(model) }
    val scope = rememberCoroutineScope()
    val selected = store.selectedKey
    var busy by remember(store) { mutableStateOf(false) }
    @Suppress("DEPRECATION")
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(store) {
        if (store.selectedKey == null) store.refreshList()
    }
    LaunchedEffect(store, selected) {
        if (selected != null) {
            store.open(selected)
            while (true) {
                delay(30_000L)
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) store.poll(selected)
            }
        }
    }
    BackHandler(enabled = selected != null) { store.selectedKey = null; store.error = null }

    val grindr = store.grindr
    val resolve: (GroupMember) -> GroupMember = remember(store, model.cards, model.conversations) {
        { member ->
            if (member.hidden) member else {
                val fetched = store.profiles[member.id]
                val source = if (member.id.startsWith("g:")) Source.grindr else Source.sniffies
                val card = model.cards.firstOrNull { it.source == source && it.id == member.id }
                val chat = model.conversations.firstOrNull { it.source == source && it.userId == member.id }
                if (fetched?.hidden == true) member.copy(name = "", photo = emptyList(), age = null, online = false, hidden = true)
                else member.copy(
                    name = listOf(card?.name, chat?.name, fetched?.name, member.name).firstOrNull { !it.isNullOrBlank() }.orEmpty(),
                    photo = listOf(fetched?.photo, member.photo, card?.photo, chat?.photo).firstOrNull { !it.isNullOrEmpty() }.orEmpty(),
                    age = fetched?.age ?: member.age ?: card?.age ?: chat?.age,
                    online = fetched?.online ?: (member.online || card?.online == true || chat?.online == true),
                )
            }
        }
    }
    val openMember: (GroupMember, Source) -> Unit = { raw, source ->
        val m = if (source == Source.grindr) {
            if (raw.hidden) raw else {
                val card = model.cards.firstOrNull { it.source == Source.grindr && it.id == raw.id }
                raw.copy(name = raw.name.ifBlank { card?.name.orEmpty() }, age = raw.age ?: card?.age)
            }
        } else resolve(raw)
        if (!m.hidden && m.id.isNotEmpty()) {
            val known = model.cards.firstOrNull { it.source == source && it.id == m.id }
            val chat = model.conversations.firstOrNull {
                it.source == source && it.userId == m.id &&
                    (source == Source.grindr || it.accountKey.isEmpty() || it.accountKey == account)
            }
            onOpenProfile(
                Card(
                    id = m.id, source = source, name = m.name, age = m.age,
                    distanceMiles = known?.distanceMiles, online = m.online, photo = m.photo,
                    conversationId = chat?.conversationId,
                    accountKey = if (source == Source.sniffies) account.orEmpty() else "",
                ),
            )
        }
    }

    CommunityGroupsContent(
        groups = store.groups,
        selected = store.selected,
        messages = store.messages[selected].orEmpty(),
        profiles = if (grindr != null) store.profiles else store.profiles.filterKeys { !it.startsWith("g:") },
        resolve = resolve,
        signedIn = store.sniffies != null || grindr != null,
        anonymous = anonymous,
        loading = store.loading || busy,
        busy = busy,
        error = store.error,
        premiumBlocked = store.premiumBlocked,
        initialDraft = store.drafts[selected].orEmpty(),
        onDraft = { text -> selected?.let { store.drafts[it] = text } },
        onFeed = onFeed,
        onRefresh = {
            scope.launch {
                if (selected != null) store.open(selected, force = true) else store.refreshList(force = true)
            }
        },
        onOpen = { store.selectedKey = it.key; store.error = null },
        onBack = { store.selectedKey = null; store.error = null },
        onMember = openMember,
        onPhoto = onOpenPhoto,
        onDismissError = { store.error = null },
        onAction = { group, action ->
            if (!busy) {
                busy = true
                val known = model.conversations.any {
                    it.source == Source.sniffies && it.userId == group.hostId &&
                        (it.accountKey.isEmpty() || it.accountKey == account)
                }
                scope.launch {
                    try {
                        val done = store.act(group.key, action, known)
                        if (done && action == GroupAction.ACCEPT) store.open(group.key)
                    } finally {
                        busy = false
                    }
                }
            }
        },
        onSend = { group, text, done ->
            if (!busy) {
                busy = true
                scope.launch {
                    try {
                        if (store.send(group.key, text)) done()
                    } finally {
                        busy = false
                    }
                }
            }
        },
    )
}

@Composable
private fun GroupIcon(icon: Int, description: String, onClick: () -> Unit, enabled: Boolean = true) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        SymIcon(icon, contentDescription = null, tint = if (enabled) CB.text else CB.muted, modifier = Modifier.size(21.dp))
    }
}

@Composable
private fun GroupPicture(group: CommunityGroup, size: Int) {
    var revealed by remember(group.key, group.photo) { mutableStateOf(false) }
    val sensitive = group.sensitivePhoto && !revealed
    val hidden = group.photo.isNotEmpty() && (PrivacyState.on || sensitive)
    val shape = RoundedCornerShape(10.dp)
    val description = stringResource(if (hidden) R.string.groups_show_photo else R.string.groups_photo)
    Box(Modifier.size(size.dp).clip(shape).background(CB.background).border(1.dp, CB.of(group.source).copy(alpha = 0.65f), shape),
        contentAlignment = Alignment.Center) {
        if (group.photo.isEmpty()) {
            SymIcon(R.drawable.sym_groups, contentDescription = null, tint = CB.of(group.source), modifier = Modifier.size((size / 2).dp))
        } else {
            CommunityImage(
                urls = group.photo, description = description, modifier = Modifier.fillMaxSize(),
                crop = true, hidden = hidden,
                onTap = if (sensitive) ({ revealed = true }) else null,
            )
            if (sensitive) {
                SymIcon(R.drawable.sym_visibility, contentDescription = null, tint = CB.text, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun groupName(g: CommunityGroup): String = g.name.ifBlank { stringResource(R.string.groups_unnamed) }

@Composable
private fun groupMeta(g: CommunityGroup): String {
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val count = if (g.memberCount == 1) stringResource(R.string.groups_member_one)
        else stringResource(R.string.groups_members_count, g.memberCount)
    return listOfNotNull(
        count,
        g.distanceMiles?.let { PresenceText.distanceValue(it, locale) },
        g.lastActivity?.let { PresenceText.ago(it, System.currentTimeMillis(), locale) },
    ).joinToString(" · ")
}

@Composable
private fun membershipLabel(g: CommunityGroup): String? = when {
    g.closed -> stringResource(R.string.groups_closed)
    else -> when (g.membership) {
        GroupMembership.HOST -> stringResource(R.string.groups_host)
        GroupMembership.ATTENDING -> stringResource(R.string.groups_joined)
        GroupMembership.REQUESTED -> stringResource(R.string.groups_requested)
        GroupMembership.INVITED -> stringResource(R.string.groups_invited)
        else -> null
    }
}

@Composable
private fun memberName(m: GroupMember): String = when {
    m.hidden -> stringResource(R.string.groups_hidden)
    m.name.isNotBlank() -> m.name
    else -> stringResource(R.string.groups_member) + if (m.id.isNotBlank()) " · " + m.id.removePrefix("g:").takeLast(4).uppercase(Locale.US) else ""
}

@Composable
private fun GroupRow(g: CommunityGroup, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CB.card)
            .border(0.5.dp, CB.line, RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        GroupPicture(g, 44)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(groupName(g), color = CB.text, fontSize = 14.sp, lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(groupMeta(g), color = CB.muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(g.source.label, color = CB.of(g.source), fontSize = 11.sp, lineHeight = 14.sp)
                membershipLabel(g)?.let {
                    Text(it, color = CB.muted, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        SymIcon(R.drawable.sym_chevron_right, contentDescription = null, tint = CB.muted, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun GroupInput(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    clear: String? = null,
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier.heightIn(min = 40.dp).clip(shape).background(CB.card).border(0.5.dp, CB.line, shape)
            .padding(start = 12.dp, end = if (clear != null && value.isNotEmpty()) 2.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = value, onValueChange = onChange, enabled = enabled, singleLine = singleLine,
            maxLines = if (singleLine) 1 else 4,
            textStyle = TextStyle(color = if (enabled) CB.text else CB.muted, fontSize = 14.sp, lineHeight = 18.sp),
            cursorBrush = SolidColor(CB.blue),
            modifier = Modifier.weight(1f).padding(vertical = 8.dp).semantics { contentDescription = hint },
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) Text(hint, color = CB.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    inner()
                }
            },
        )
        if (clear != null && value.isNotEmpty()) GroupIcon(R.drawable.sym_close, clear, { onChange("") })
    }
}

@Composable
private fun GroupButton(label: String, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    TextButton(
        onClick = onClick, enabled = enabled,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
        modifier = Modifier.heightIn(min = 36.dp),
    ) {
        Text(label, color = if (!enabled) CB.muted else if (danger) CB.danger else CB.blue, fontSize = 13.sp, lineHeight = 16.sp)
    }
}

@Composable
internal fun CommunityGroupsContent(
    groups: List<CommunityGroup>,
    selected: CommunityGroup?,
    messages: List<GroupMessage>,
    profiles: Map<String, GroupMember>,
    signedIn: Boolean = true,
    anonymous: Boolean = false,
    loading: Boolean = false,
    busy: Boolean = false,
    error: GroupError? = null,
    premiumBlocked: Set<String> = emptySet(),
    initialDraft: String = "",
    initialChat: Boolean = false,
    resolve: (GroupMember) -> GroupMember = { m ->
        val p = profiles[m.id]
        if (m.hidden || p == null) m else if (p.hidden) p.copy(host = m.host)
        else p.copy(host = m.host, name = p.name.ifBlank { m.name })
    },
    onDraft: (String) -> Unit = {},
    onFeed: () -> Unit = {},
    onRefresh: () -> Unit = {},
    onOpen: (CommunityGroup) -> Unit = {},
    onBack: () -> Unit = {},
    onMember: (GroupMember, Source) -> Unit = { _, _ -> },
    onPhoto: (List<String>) -> Unit = {},
    onDismissError: () -> Unit = {},
    onAction: (CommunityGroup, GroupAction) -> Unit = { _, _ -> },
    onSend: (CommunityGroup, String, () -> Unit) -> Unit = { _, _, _ -> },
) {
    var filter by rememberSaveable { mutableStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().background(CB.background).composerInsets()) {
        if (selected == null) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(context.getString(R.string.groups_title), color = CB.text, fontSize = 18.sp, lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (signedIn) GroupIcon(R.drawable.sym_refresh, stringResource(R.string.groups_refresh), onRefresh, !loading)
            }
            CommunitySectionSwitch(groups = true) { if (!it) onFeed() }
        }
        if (loading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp), color = CB.blue, trackColor = CB.background)
        }
        if (error != null) {
            val text = stringResource(error.resource) + if (error.detail.isNotBlank()) " (" + error.detail + ")" else ""
            Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(text, color = CB.danger, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.weight(1f), maxLines = 3, overflow = TextOverflow.Ellipsis)
                GroupIcon(R.drawable.sym_close, stringResource(R.string.groups_cancel), onDismissError)
            }
        }
        if (selected != null) {
            GroupDetail(
                g = selected, messages = messages, profiles = profiles, resolve = resolve,
                anonymous = anonymous, busy = busy, premium = selected.key in premiumBlocked,
                initialDraft = initialDraft, initialChat = initialChat, onDraft = onDraft,
                onRefresh = onRefresh, onBack = onBack, onMember = onMember, onPhoto = onPhoto,
                onAction = onAction, onSend = onSend,
            )
        } else if (!signedIn) {
            Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.groups_signin), color = CB.muted, fontSize = 14.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
            }
        } else {
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                GroupInput(query, { query = it }, stringResource(R.string.groups_search), Modifier.fillMaxWidth(),
                    clear = stringResource(R.string.groups_clear))
                GroupSegments(
                    listOf(stringResource(R.string.groups_all), stringResource(R.string.groups_mine), stringResource(R.string.groups_nearby)),
                    filter, { filter = it },
                )
            }
            val shown = groups.filter { g ->
                val own = g.joined || g.membership == GroupMembership.REQUESTED || g.membership == GroupMembership.INVITED
                val matchesFilter = when (filter) { 1 -> own; 2 -> !g.joined; else -> true }
                matchesFilter && (query.isBlank() || g.name.contains(query.trim(), true) || g.description.contains(query.trim(), true))
            }.let { list -> if (filter == 2) list.sortedBy { it.distanceMiles ?: Double.POSITIVE_INFINITY } else list }
            if (shown.isEmpty() && !loading) {
                Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.groups_empty), color = CB.muted, fontSize = 14.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
                }
            } else {
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    items(shown, key = { it.key }) { g -> GroupRow(g) { onOpen(g) } }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.GroupDetail(
    g: CommunityGroup,
    messages: List<GroupMessage>,
    profiles: Map<String, GroupMember>,
    resolve: (GroupMember) -> GroupMember,
    anonymous: Boolean,
    busy: Boolean,
    premium: Boolean,
    initialDraft: String,
    initialChat: Boolean,
    onDraft: (String) -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    onMember: (GroupMember, Source) -> Unit,
    onPhoto: (List<String>) -> Unit,
    onAction: (CommunityGroup, GroupAction) -> Unit,
    onSend: (CommunityGroup, String, () -> Unit) -> Unit,
) {
    var chat by rememberSaveable(g.key) { mutableStateOf(initialChat || g.joined) }
    var expanded by rememberSaveable(g.key) { mutableStateOf(false) }
    var draft by remember(g.key) { mutableStateOf(initialDraft) }
    var confirm by remember(g.key) { mutableStateOf<GroupAction?>(null) }
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val listState = rememberLazyListState()
    val keyboardOpen = keyboardHeight() > 0

    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 2.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        GroupIcon(R.drawable.sym_arrow_back, stringResource(R.string.groups_back), onBack)
        GroupPicture(g, 36)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(groupName(g), color = CB.text, fontSize = 16.sp, lineHeight = 19.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(g.source.label + (membershipLabel(g)?.let { " · " + it } ?: ""), color = CB.of(g.source),
                fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        GroupIcon(R.drawable.sym_refresh, stringResource(R.string.groups_refresh), onRefresh, !busy)
    }

    if (!(keyboardOpen && chat && g.joined)) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(groupMeta(g), color = CB.muted, fontSize = 12.sp, lineHeight = 16.sp)
        if (g.description.isNotBlank()) {
            Text(g.description, color = CB.text, fontSize = 13.sp, lineHeight = 17.sp,
                maxLines = if (expanded) 12 else 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded })
        }
        if (expanded) {
            g.startsAt?.let {
                Text(stringResource(R.string.groups_starts, SimpleDateFormat("d MMM, HH:mm", locale).format(Date(it))),
                    color = CB.muted, fontSize = 12.sp, lineHeight = 16.sp)
            }
            if (g.joined && g.address.isNotBlank()) Text(g.address, color = CB.muted, fontSize = 12.sp, lineHeight = 16.sp)
        }
        if (g.source == Source.sniffies && g.membership != GroupMembership.HOST) {
            val actions: List<Pair<GroupAction, Int>> = when (g.membership) {
                GroupMembership.NONE -> if (!g.closed) listOf(GroupAction.REQUEST to R.string.groups_request) else emptyList()
                GroupMembership.INVITED -> if (!g.closed) listOf(
                    GroupAction.ACCEPT to R.string.groups_accept, GroupAction.REJECT to R.string.groups_reject,
                ) else listOf(GroupAction.REJECT to R.string.groups_reject)
                GroupMembership.ATTENDING -> listOf(GroupAction.LEAVE to R.string.groups_leave)
                GroupMembership.REQUESTED -> listOf(GroupAction.LEAVE to R.string.groups_cancel_request)
                else -> emptyList()
            }
            if (actions.isNotEmpty()) {
                @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    actions.forEach { (action, label) ->
                        val allowed = !busy && !(anonymous && (action == GroupAction.REQUEST || action == GroupAction.ACCEPT)) &&
                            !(g.full && action == GroupAction.REQUEST)
                        GroupButton(stringResource(label), allowed, action == GroupAction.LEAVE || action == GroupAction.REJECT) {
                            if (action == GroupAction.ACCEPT) onAction(g, action) else confirm = action
                        }
                    }
                    if (g.description.isNotBlank() || g.address.isNotBlank() || g.startsAt != null) {
                        GroupButton(stringResource(if (expanded) R.string.groups_less else R.string.groups_more)) { expanded = !expanded }
                    }
                }
            } else if (g.startsAt != null || g.description.isNotBlank()) {
                GroupButton(stringResource(if (expanded) R.string.groups_less else R.string.groups_more)) { expanded = !expanded }
            }
            if (anonymous && (g.membership == GroupMembership.NONE || g.membership == GroupMembership.INVITED)) {
                Text(stringResource(R.string.groups_register), color = CB.muted, fontSize = 12.sp, lineHeight = 16.sp)
            }
        } else if (g.description.isNotBlank() || g.address.isNotBlank() || g.startsAt != null) {
            GroupButton(stringResource(if (expanded) R.string.groups_less else R.string.groups_more)) { expanded = !expanded }
        }
    }

    }

    Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp)) {
        GroupSegments(
            listOf(
                stringResource(R.string.groups_chat),
                stringResource(R.string.groups_members) + " (" + g.memberCount + ")",
            ),
            if (chat) 0 else 1,
            { chat = it == 0 },
        )
    }

    if (chat) {
        if (!g.joined) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.groups_members_only), color = CB.muted, fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center)
            }
        } else {
            LaunchedEffect(g.key, messages.lastOrNull()?.id, keyboardOpen) {
                if (messages.isNotEmpty()) {
                    androidx.compose.runtime.withFrameNanos { }
                    listState.scrollToItem(messages.lastIndex)
                }
            }
            if (messages.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.groups_no_messages), color = CB.muted, fontSize = 13.sp, lineHeight = 17.sp)
                }
            } else {
                LazyColumn(
                    state = listState, modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    items(messages, key = { it.id }) { m ->
                        val author = g.members.firstOrNull { it.id == m.author }
                            ?: profiles[m.author] ?: GroupMember(id = m.author)
                        val resolved = if (g.source == Source.sniffies) resolve(author) else {
                            if (author.name.isNotBlank()) author else resolve(author)
                        }
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
                            Column(
                                Modifier.fillMaxWidth(0.88f).clip(RoundedCornerShape(12.dp))
                                    .background(if (m.mine) CB.blue.copy(alpha = 0.16f) else CB.card)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                val time = m.at?.let { SimpleDateFormat("HH:mm", locale).format(Date(it)) }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        if (m.mine) stringResource(R.string.groups_you) else memberName(resolved),
                                        color = if (m.mine) CB.blue else CB.text, fontSize = 12.sp, lineHeight = 15.sp,
                                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    time?.let { Text(it, color = CB.muted, fontSize = 11.sp, lineHeight = 14.sp) }
                                }
                                if (m.deleted) {
                                    Text(stringResource(R.string.groups_deleted), color = CB.muted, fontSize = 13.sp, lineHeight = 17.sp)
                                } else {
                                    if (m.body.isNotBlank()) Text(m.body, color = CB.text, fontSize = 14.sp, lineHeight = 18.sp)
                                    if (m.image.isNotEmpty()) {
                                        CommunityPhoto(
                                            m.image, description = stringResource(R.string.groups_chat_photo),
                                            modifier = Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(8.dp)),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        val enabled = g.canPost && !premium
        val reason = when {
            premium -> R.string.groups_premium
            g.closed -> R.string.groups_closed_chat
            !g.joined -> R.string.groups_members_only
            !g.canPost -> R.string.groups_grindr_readonly
            else -> null
        }
        if (reason != null && (g.joined || premium)) {
            Text(stringResource(reason), color = CB.muted, fontSize = 12.sp, lineHeight = 16.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp))
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            GroupInput(
                value = draft,
                onChange = { draft = it.take(2000); onDraft(draft) },
                hint = stringResource(if (premium) R.string.groups_premium_hint else R.string.groups_write),
                modifier = Modifier.weight(1f), enabled = enabled && !busy, singleLine = false,
            )
            Button(
                onClick = {
                    val text = draft.trim()
                    if (text.isNotEmpty() && enabled && !busy) onSend(g, text) { draft = "" }
                },
                enabled = enabled && !busy && draft.isNotBlank(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 44.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CB.blue, contentColor = CB.ink),
            ) { Text(stringResource(R.string.groups_send), fontSize = 13.sp, lineHeight = 16.sp) }
        }
    } else {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            items(g.members, key = { it.id }) { raw ->
                val m = if (g.source == Source.grindr && !raw.hidden) {
                    val r = resolve(raw.copy())
                    raw.copy(
                        name = raw.name.ifBlank { r.name },
                        photo = raw.photo.ifEmpty { r.photo },
                        age = raw.age ?: r.age,
                        online = raw.online || r.online,
                    )
                } else resolve(raw)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CB.card)
                        .clickable(enabled = !m.hidden, role = Role.Button) { onMember(m, g.source) }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    CommunityImage(
                        urls = if (m.hidden) emptyList() else m.photo,
                        description = memberName(m),
                        modifier = Modifier.size(36.dp).clip(CircleShape),
                        crop = true, hidden = PrivacyState.on && m.photo.isNotEmpty(),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            memberName(m) + (m.age?.takeIf { !m.hidden }?.let { ", " + it } ?: ""),
                            color = CB.text, fontSize = 14.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (m.host) Text(stringResource(R.string.groups_host), color = CB.muted, fontSize = 11.sp, lineHeight = 14.sp)
                    }
                    if (!m.hidden) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(if (m.online) CB.online else CB.muted))
                            Text(stringResource(if (m.online) R.string.groups_online else R.string.groups_offline),
                                color = if (m.online) CB.online else CB.muted, fontSize = 11.sp, lineHeight = 14.sp)
                        }
                    }
                }
            }
        }
    }

    confirm?.let { action ->
        val message = when (action) {
            GroupAction.LEAVE -> R.string.groups_confirm_leave
            GroupAction.REJECT -> R.string.groups_confirm_reject
            else -> R.string.groups_confirm_request
        }
        AlertDialog(
            onDismissRequest = { confirm = null },
            containerColor = CB.card,
            title = { Text(groupName(g), color = CB.text, fontSize = 17.sp) },
            text = { Text(stringResource(message), color = CB.text, fontSize = 14.sp) },
            confirmButton = {
                GroupButton(stringResource(R.string.groups_confirm), danger = action != GroupAction.REQUEST) {
                    confirm = null
                    onAction(g, action)
                }
            },
            dismissButton = { GroupButton(stringResource(R.string.groups_cancel)) { confirm = null } },
        )
    }
}
