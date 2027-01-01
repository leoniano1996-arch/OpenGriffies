package website.ctrlaltorion.opengriffies
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A compact search box with a clear button. */
@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSearch: (() -> Unit)? = null,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder, fontSize = 14.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
        singleLine = true,
        shape = RoundedCornerShape(28.dp),
        leadingIcon = { SymIcon(R.drawable.sym_search, tint = CB.muted, modifier = Modifier.size(20.dp)) },
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { onValueChange("") }) {
                    SymIcon(R.drawable.sym_close, contentDescription = "Clear search", tint = CB.muted)
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            keyboard?.hide()
            onSearch?.invoke()
        }),
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp),
    )
}

/** "Sort: …" button that opens the list of orders. */
@Composable
fun SortSelector(
    current: ProfileSort,
    options: List<ProfileSort>,
    onPick: (ProfileSort) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        TextButton(onClick = { open = true }, modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(28.dp)).background(CB.card).border(1.dp, CB.line, RoundedCornerShape(28.dp))) {
            SymIcon(R.drawable.sym_swap_vert, contentDescription = androidx.compose.ui.res.stringResource(R.string.neglax_sort), tint = CB.blue, modifier = Modifier.size(18.dp))
            androidx.compose.foundation.layout.Spacer(Modifier.size(6.dp))
            Text(current.label, color = CB.text, fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    trailingIcon = if (option == current) {
                        { SymIcon(R.drawable.sym_check, contentDescription = null) }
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

/** Search box and sort button on one row, used by Nearby and the Harem. */
@Composable
fun SearchSortRow(
    query: String,
    onQuery: (String) -> Unit,
    placeholder: String,
    sort: ProfileSort,
    options: List<ProfileSort>,
    onSort: (ProfileSort) -> Unit,
    onSearch: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SearchField(query, onQuery, placeholder, Modifier.weight(1f), onSearch)
        SortSelector(sort, options, onSort)
    }
}

/** Open a web link that is not a profile in the browser. */
fun openInBrowser(context: android.content.Context, url: String): Boolean {
    val target = ProfileLinks.browserUrl(url) ?: return false
    return try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) {
        false
    }
}
