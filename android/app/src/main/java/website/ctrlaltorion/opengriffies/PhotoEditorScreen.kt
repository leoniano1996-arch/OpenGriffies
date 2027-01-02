package website.ctrlaltorion.opengriffies

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider

/** Make the editor window fill the screen; its content then pads itself away from system bars. */
@Composable
internal fun FullScreenPhotoDialogWindow() {
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window != null) {
            val params = window.attributes
            val fill = android.view.WindowManager.LayoutParams.MATCH_PARENT
            if (params.width != fill || params.height != fill) window.setLayout(fill, fill)
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                val attrs = window.attributes
                val mode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                if (attrs.layoutInDisplayCutoutMode != mode) {
                    attrs.layoutInDisplayCutoutMode = mode
                    window.attributes = attrs
                }
            }
        }
    }
}

/** Centred crop presets: square, then 4:5 portrait, then the whole photo again. */
internal fun nextCropPreset(current: ImagePrep.CropBox, width: Int, height: Int): ImagePrep.CropBox {
    fun centred(ratio: Float): ImagePrep.CropBox {
        val image = width.toFloat() / height.coerceAtLeast(1).toFloat()
        var w = 1f
        var h = 1f
        if (image > ratio) w = ratio / image else h = image / ratio
        if (w > 0.99f && h > 0.99f) {
            w = 0.8f
            h = 0.8f
        }
        w = w.coerceIn(0.15f, 1f)
        h = h.coerceIn(0.15f, 1f)
        return ImagePrep.CropBox((1f - w) / 2f, (1f - h) / 2f, w, h)
    }
    val square = centred(1f)
    val portrait = centred(0.8f)
    return when {
        current.untouched -> square
        current == square && portrait != square -> portrait
        current == square || current == portrait -> ImagePrep.CropBox(0f, 0f, 1f, 1f)
        else -> square
    }
}

@Composable
internal fun PhotoEditorScreen(
    image: Bitmap?,
    error: String?,
    crop: ImagePrep.CropBox,
    busy: Boolean,
    ready: Boolean,
    canReset: Boolean,
    takenOnGrindrAvailable: Boolean,
    stamp: Boolean,
    onCrop: (ImagePrep.CropBox) -> Unit,
    onStamp: (Boolean) -> Unit,
    onCropPreset: () -> Unit,
    onFlip: () -> Unit,
    onRotate: () -> Unit,
    onReset: () -> Unit,
    onSend: () -> Unit,
    onCancel: () -> Unit,
) {
    Layout(
        content = {
            Column(Modifier.fillMaxWidth().testTag("photo-editor-top")) {
                Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Add photo",
                        color = CB.text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                    )
                    if (takenOnGrindrAvailable) {
                        IconButton(
                            onClick = { onStamp(!stamp) },
                            enabled = !busy,
                            modifier = Modifier.size(48.dp)
                                .background(if (stamp) CB.blue else Color.Transparent, RoundedCornerShape(12.dp))
                                .semantics {
                                    contentDescription = "Taken on Grindr watermark"
                                    role = Role.Switch
                                    stateDescription = if (stamp) "On" else "Off"
                                },
                        ) {
                            SymIcon(
                                R.drawable.sym_photo_watermark,
                                contentDescription = null,
                                tint = if (stamp) CB.ink else CB.text,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
                if (error != null) {
                    Text(
                        error,
                        color = CB.danger,
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
            }
            PhotoPreviewArea(
                image,
                error,
                crop,
                stamp,
                onCrop,
                Modifier.fillMaxSize().clipToBounds().padding(vertical = 4.dp).testTag("photo-editor-preview"),
            )
            Column(
                Modifier.fillMaxWidth().background(CB.background).padding(top = 4.dp).testTag("photo-editor-bottom"),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().height(48.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PhotoToolButton(R.drawable.sym_close, "Cancel", !busy, onCancel)
                    PhotoToolButton(R.drawable.sym_photo_crop, "Crop", !busy && ready, onCropPreset)
                    PhotoToolButton(R.drawable.sym_photo_flip, "Flip", !busy && ready, onFlip)
                    PhotoToolButton(R.drawable.sym_photo_rotate, "Rotate", !busy && ready, onRotate)
                    PhotoToolButton(R.drawable.sym_photo_reset, "Reset edits", !busy && canReset, onReset)
                }
                PhotoSendButton(busy, ready, onSend)
            }
        },
        modifier = Modifier
            .fillMaxSize()
            .background(CB.background)
            .safeDrawingPadding()
            .imePadding()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag("photo-editor"),
    ) { measurables, constraints ->
        val w = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
        val h = if (constraints.hasBoundedHeight) constraints.maxHeight else constraints.minHeight
        // Reserve the bottom controls and Send first; the photo only gets what is left.
        val bottom = measurables[2].measure(Constraints(minWidth = w, maxWidth = w, maxHeight = h))
        val top = measurables[0].measure(
            Constraints(minWidth = w, maxWidth = w, maxHeight = (h - bottom.height).coerceAtLeast(0)),
        )
        val middleHeight = (h - bottom.height - top.height).coerceAtLeast(0)
        val middle = measurables[1].measure(Constraints.fixed(w, middleHeight))
        layout(w, h) {
            top.placeRelative(0, 0)
            middle.placeRelative(0, top.height)
            bottom.placeRelative(0, h - bottom.height)
        }
    }
}

@Composable
internal fun PhotoToolButton(icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        SymIcon(
            icon,
            contentDescription = label,
            tint = if (enabled) CB.text else CB.muted.copy(alpha = 0.4f),
            modifier = Modifier.size(24.dp),
        )
    }
}

/** Size in pixels of an image fitted whole inside the available area. */
internal fun fittedPhotoSize(imageW: Int, imageH: Int, availableW: Int, availableH: Int): IntSize {
    if (imageW <= 0 || imageH <= 0 || availableW <= 0 || availableH <= 0) return IntSize.Zero
    val scale = minOf(availableW.toFloat() / imageW, availableH.toFloat() / imageH)
    return IntSize(
        (imageW * scale).toInt().coerceIn(1, availableW),
        (imageH * scale).toInt().coerceIn(1, availableH),
    )
}

@Composable
private fun PhotoPreviewArea(
    img: Bitmap?,
    error: String?,
    crop: ImagePrep.CropBox,
    stamp: Boolean,
    onCrop: (ImagePrep.CropBox) -> Unit,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        if (img == null) {
            if (error == null) CircularProgressIndicator(color = CB.blue)
        } else if (constraints.hasBoundedWidth && constraints.hasBoundedHeight) {
            val fitted = fittedPhotoSize(img.width, img.height, constraints.maxWidth, constraints.maxHeight)
            if (fitted.width > 0 && fitted.height > 0) {
                with(LocalDensity.current) {
                    PhotoCropFrame(
                        bitmap = img,
                        crop = crop,
                        stamp = stamp,
                        frameW = fitted.width.toDp(),
                        frameH = fitted.height.toDp(),
                        onCrop = onCrop,
                    )
                }
            }
        }
    }
}

@Composable
internal fun PhotoSendButton(busy: Boolean, ready: Boolean, onSend: () -> Unit, label: String = "Send") {
    Button(
        onClick = onSend,
        enabled = !busy && ready,
        colors = ButtonDefaults.buttonColors(containerColor = CB.blue, contentColor = CB.ink),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().height(48.dp),
    ) {
        Text(
            if (busy) "Sending…" else label,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
