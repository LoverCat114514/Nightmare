package com.abrah.nightmare.canvas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.abrah.nightmare.R
import com.abrah.nightmare.ui.NoteTextStyle
import com.abrah.nightmare.ui.StudioButton
import com.abrah.nightmare.ui.StudioTextButton
import com.abrah.nightmare.ui.studio
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * ⭐ **Original vs upscaled** on a node page (local feature, 2026-12-24): the Original half gets a Compare button that
 * opens a divider view of the two pictures at the same region, so a real enlargement (new sharp detail) reads
 * differently from a blurry interpolation.
 *
 * ⚠ Distinct from [ComparePicture]'s input-vs-output comparison: its own button word, title, handle and state text.
 * The button owns its dialog state so the inspector body only adds one call.
 */
@Composable
internal fun UpscaleCompareButton(original: ImageBitmap, upscaled: ImageBitmap) {
    var open by remember(original, upscaled) { mutableStateOf(false) }
    StudioTextButton(
        onClick = { open = true },
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
    ) {
        Text(stringResource(R.string.upscale_compare_open), style = NoteTextStyle)
    }
    if (open) UpscaleCompareDialog(original, upscaled, onDismiss = { open = false })
}

@Composable
internal fun UpscaleCompareDialog(original: ImageBitmap, upscaled: ImageBitmap, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.upscale_compare_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SizePill(original.width, original.height)
                    Text(
                        "→",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SizePill(upscaled.width, upscaled.height)
                    upscaleFactor(original.width, original.height, upscaled.width, upscaled.height)?.let { factor ->
                        Text(
                            factor,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.studio.accentText,
                        )
                    }
                }
                ComparePicture(
                    after = upscaled,
                    before = original,
                    beforeRect = CropRect(0f, 0f, 1f, 1f),
                    contentDescription = stringResource(R.string.upscale_compare_cd),
                    box = Modifier.heightIn(max = pictureCap()),
                    onClick = {},
                    handleLabel = R.string.upscale_compare_handle_cd,
                    handleState = R.string.upscale_compare_handle_state,
                )
            }
        },
        confirmButton = {
            StudioButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        },
    )
}

/**
 * ⭐ How much larger the upscaled picture is, e.g. "4×" for 512x512 → 2048x2048; null when it is not larger or a size
 * is invalid. ⚠ Uses the smaller of the width and height ratios, so a changed aspect never overstates the gain.
 */
internal fun upscaleFactor(
    originalWidth: Int,
    originalHeight: Int,
    upscaledWidth: Int,
    upscaledHeight: Int,
): String? {
    if (originalWidth <= 0 || originalHeight <= 0 || upscaledWidth <= 0 || upscaledHeight <= 0) return null
    val ratio = minOf(upscaledWidth.toFloat() / originalWidth, upscaledHeight.toFloat() / originalHeight)
    if (ratio <= 1.001f) return null
    return if (abs(ratio - ratio.roundToInt()) < 0.05f) "${ratio.roundToInt()}×"
    else String.format(java.util.Locale.US, "%.1f×", ratio)
}
