package website.ctrlaltorion.opengriffies

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Grindr taps: https://opengrind.org/grindr-api/interest/taps */
enum class GrindrTapType(val id: Int, internal val label: Int, internal val emoji: String) {
    Friendly(0, R.string.grindr_tap_friendly, "👋"),
    Hot(1, R.string.grindr_tap_hot, "🔥"),
    Looking(2, R.string.grindr_tap_looking, "😈");
}

internal object GrindrTaps {
    const val path = "/v2/taps/add"

    fun recipient(userId: String): Long? {
        if (!userId.startsWith("g:")) return null
        val id = userId.removePrefix("g:")
        if (id.isEmpty() || !id.all { it in '0'..'9' }) return null
        return id.toLongOrNull()?.takeIf { it > 0 }
    }

    fun body(recipientId: Long, type: GrindrTapType): JSONObject =
        JSONObject().put("recipientId", recipientId).put("tapType", type.id)
}

@Composable
internal fun GrindrTapButton(model: AppModel, card: Card) {
    if (card.source != Source.grindr || !model.canSendGrindrTap(card)) return
    key(card.id, card.source) {
        GrindrTapControl { type -> model.sendGrindrTap(card, type) }
    }
}

@Composable
internal fun GrindrTapControl(onSend: suspend (GrindrTapType) -> Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var expanded by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                enabled = !sending && !sent,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (sending) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = CB.blue)
                    Spacer(Modifier.width(8.dp))
                } else {
                    Icon(Icons.Filled.Favorite, contentDescription = null, tint = if (sent) CB.muted else CB.blue, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    stringResource(
                        when {
                            sending -> R.string.grindr_tap_sending
                            sent -> R.string.grindr_tap_done
                            else -> R.string.grindr_tap
                        }
                    ),
                    color = if (sending || sent) CB.muted else CB.blue,
                )
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                for (type in GrindrTapType.entries) {
                    DropdownMenuItem(
                        text = { Text(type.emoji + "  " + stringResource(type.label)) },
                        onClick = {
                            expanded = false
                            if (!sending && !sent) {
                                sending = true
                                snackbar.currentSnackbarData?.dismiss()
                                scope.launch {
                                    val message = try {
                                        val mutual = onSend(type)
                                        sent = true
                                        context.getString(if (mutual) R.string.grindr_tap_mutual else R.string.grindr_tap_success)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: ApiError) {
                                        when (e.status) {
                                            425 -> {
                                                sent = true
                                                context.getString(R.string.grindr_tap_already)
                                            }
                                            401 -> context.getString(R.string.grindr_tap_signin)
                                            429 -> context.getString(R.string.grindr_tap_limit)
                                            else -> context.getString(R.string.grindr_tap_error, e.status)
                                        }
                                    } catch (e: Exception) {
                                        context.getString(R.string.grindr_tap_failed)
                                    } finally {
                                        sending = false
                                    }
                                    snackbar.showSnackbar(message)
                                }
                            }
                        },
                    )
                }
            }
        }
        SnackbarHost(snackbar) { data ->
            Snackbar(data, modifier = Modifier.padding(top = 8.dp))
        }
    }
}
