package website.ctrlaltorion.opengriffies
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FiltersScreen(model: AppModel, onBack: () -> Unit) {
    val f = model.filters
    // Heights 4′10″ to 7′0″ and weights 90–350 lb, stored as cm and kg like the desktop app.
    val heights = (58..84).map { Math.round(it * 2.54).toInt() }
    val weights = (90..350 step 10).map { Math.round(it / 2.20462 * 10) / 10.0 }
    val distances = listOf(1.0, 2.0, 5.0, 10.0, 25.0, 50.0)

    Column(Modifier.fillMaxSize().background(CB.background)) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = onBack) { SymIcon(R.drawable.sym_arrow_back, contentDescription = "Back", tint = CB.text) }
            },
            title = { Text("Filters", fontWeight = FontWeight.Bold) },
            actions = {
                TextButton(onClick = { model.resetFilters() }, enabled = f.isActive) {
                    Text("Reset", color = if (f.isActive) CB.blue else CB.muted)
                }
                TextButton(onClick = onBack) {
                    Text("Show ${model.visibleCards.size}", color = CB.blue, fontWeight = FontWeight.Bold)
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = CB.background, titleContentColor = CB.text),
        )
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Section("Basics") {
                SwitchRow("Has a photo", f.photoOnly) { model.updateFilters(f.copy(photoOnly = it)) }
                SwitchRow("Online now", f.onlineOnly) { model.updateFilters(f.copy(onlineOnly = it)) }
                Text("Network", color = CB.muted, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Both", f.source == null) { model.updateFilters(f.copy(source = null)) }
                    for (s in Source.entries) {
                        Chip(s.label, f.source == s) { model.updateFilters(f.copy(source = s)) }
                    }
                }
            }
            Section("Age") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Youngest ${f.ageMin}", color = CB.text, fontSize = 14.sp)
                    Text("Oldest ${if (f.ageMax == 99) "99+" else f.ageMax.toString()}", color = CB.text, fontSize = 14.sp, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                }
                RangeSlider(
                    value = f.ageMin.toFloat()..f.ageMax.toFloat(),
                    onValueChange = { range ->
                        val lo = range.start.toInt().coerceIn(18, 99)
                        val hi = range.endInclusive.toInt().coerceIn(18, 99)
                        if (lo != f.ageMin || hi != f.ageMax) {
                            model.updateFilters(f.copy(ageMin = lo, ageMax = hi))
                        }
                    },
                    valueRange = 18f..99f,
                    colors = SliderDefaults.colors(
                        thumbColor = CB.blue,
                        activeTrackColor = CB.blue,
                        inactiveTrackColor = CB.line,
                    ),
                )
                Row(Modifier.fillMaxWidth()) {
                    Text("18", color = CB.muted, fontSize = 11.sp)
                    Text("99+", color = CB.muted, fontSize = 11.sp, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                }
            }
            Section("Distance") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Any distance", f.maxMiles == null) { model.updateFilters(f.copy(maxMiles = null)) }
                    for (m in distances) {
                        Chip("${m.toInt()} mi", f.maxMiles == m) { model.updateFilters(f.copy(maxMiles = m)) }
                    }
                }
            }
            Section("Height") {
                Text("From", color = CB.muted, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Any", f.heightMinCm == null) { model.updateFilters(f.copy(heightMinCm = null)) }
                    for (cm in heights) {
                        Chip(Units.height(cm.toDouble()), f.heightMinCm == cm) { model.updateFilters(f.copy(heightMinCm = cm)) }
                    }
                }
                Text("To", color = CB.muted, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Any", f.heightMaxCm == null) { model.updateFilters(f.copy(heightMaxCm = null)) }
                    for (cm in heights) {
                        Chip(Units.height(cm.toDouble()), f.heightMaxCm == cm) { model.updateFilters(f.copy(heightMaxCm = cm)) }
                    }
                }
            }
            Section("Weight") {
                Text("From", color = CB.muted, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Any", f.weightMinKg == null) { model.updateFilters(f.copy(weightMinKg = null)) }
                    for (kg in weights) {
                        Chip(Units.weight(kg), f.weightMinKg == kg) { model.updateFilters(f.copy(weightMinKg = kg)) }
                    }
                }
                Text("To", color = CB.muted, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Any", f.weightMaxKg == null) { model.updateFilters(f.copy(weightMaxKg = null)) }
                    for (kg in weights) {
                        Chip(Units.weight(kg), f.weightMaxKg == kg) { model.updateFilters(f.copy(weightMaxKg = kg)) }
                    }
                }
            }
            Section("Body type") {
                MultiChips(Choices.bodies, f.bodies) { model.updateFilters(f.copy(bodies = it)) }
            }
            Section("Position") {
                MultiChips(Choices.positions, f.positions) { model.updateFilters(f.copy(positions = it)) }
            }
            Section("Tribes") {
                MultiChips(Choices.tribes, f.tribes) { model.updateFilters(f.copy(tribes = it)) }
                Text(
                    "Profiles that don't list a value are hidden by that filter, except Grindr profiles Grindr already matched. Most filters are also sent to Grindr, so it returns more matches.",
                    color = CB.muted,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CB.card)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = CB.text, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = CB.text, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    val compact = LocalCompactChip.current
    val background by androidx.compose.animation.animateColorAsState(if (on) CB.blue.copy(alpha = 0.18f) else CB.card, label = "chipBackground")
    val border by androidx.compose.animation.animateColorAsState(if (on) CB.blue.copy(alpha = 0.7f) else CB.line, label = "chipBorder")
    androidx.compose.foundation.layout.Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .border(1.dp, border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .heightIn(min = if (compact) 40.dp else 44.dp)
            .padding(horizontal = if (compact) 10.dp else 14.dp, vertical = if (compact) 4.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
    ) {
        androidx.compose.animation.AnimatedVisibility(visible = on) {
            SymIcon(R.drawable.sym_check, tint = CB.blue, modifier = Modifier.size(16.dp))
        }
        Text(
            label,
            color = if (on) CB.blue else CB.text,
            fontSize = 13.sp,
            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MultiChips(choices: List<Choices.Choice>, selected: Set<String>, onChange: (Set<String>) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (c in choices) {
            Chip(c.label, selected.contains(c.slug)) {
                val next = HashSet(selected)
                if (!next.add(c.slug)) next.remove(c.slug)
                onChange(next)
            }
        }
    }
}
