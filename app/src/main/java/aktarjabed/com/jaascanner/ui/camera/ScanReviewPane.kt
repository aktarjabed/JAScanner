// FILE: app/src/main/java/aktarjabed/com/jaascanner/ui/camera/ScanReviewPane.kt
package aktarjabed.com.jaascanner.ui.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import aktarjabed.com.jaascanner.core.ReviewPage
import aktarjabed.com.jaascanner.pdf.ImageFilter
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext

/**
 * The step between taking pictures and writing the PDF: pages can be turned, moved and cleaned up,
 * and nothing is saved until Save PDF is tapped. Compact enough to live beside the camera screen.
 */
@Composable
fun ScanReviewPane(
    pages: List<ReviewPage>,
    saving: Boolean,
    onRotate: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemove: (Int) -> Unit,
    onSetFilter: (Int, ImageFilter) -> Unit,
    onApplyFilterToAll: (ImageFilter) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    // A single value means every page already has that look; it also tells the "all" chips what
    // is selected without keeping a second copy of the filter state.
    val sharedFilter = pages.map { it.filter }.distinct().singleOrNull()

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                "Check the pages before saving",
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                "Set a look for one page, or apply it to all of them.",
                color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.bodySmall,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ImageFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = sharedFilter == filter,
                        onClick = { onApplyFilterToAll(filter) },
                        enabled = !saving,
                        label = { Text("All: ${filter.label}") },
                    )
                }
            }
        }

        if (pages.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    "No pages left. Go back to the camera to take another picture.",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(pages, key = { _, page -> page.file.absolutePath }) { index, page ->
                    ReviewPageCard(
                        index = index,
                        page = page,
                        pageCount = pages.size,
                        saving = saving,
                        onRotate = { onRotate(index) },
                        onMove = { to -> onMove(index, to) },
                        onRemove = { onRemove(index) },
                        onSetFilter = { filter -> onSetFilter(index, filter) },
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = onBack, enabled = !saving) { Text("Back to camera", color = Color.White) }
            Button(
                onClick = onSave,
                enabled = pages.isNotEmpty() && !saving,
                modifier = Modifier.weight(1f),
            ) { Text("Save PDF") }
        }
    }
}

@Composable
private fun ReviewPageCard(
    index: Int,
    page: ReviewPage,
    pageCount: Int,
    saving: Boolean,
    onRotate: () -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
    onSetFilter: (ImageFilter) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PageThumbnail(file = page.file, rotationQuarterTurns = page.rotationQuarterTurns)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Page ${index + 1}", style = MaterialTheme.typography.titleSmall)
                    Text(
                        page.filter.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row {
                        IconButton(onClick = onRotate, enabled = !saving) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Turn page ${index + 1}")
                        }
                        IconButton(onClick = { onMove(index - 1) }, enabled = !saving && index > 0) {
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = "Move page ${index + 1} earlier",
                            )
                        }
                        IconButton(onClick = { onMove(index + 1) }, enabled = !saving && index < pageCount - 1) {
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Move page ${index + 1} later",
                            )
                        }
                        IconButton(onClick = onRemove, enabled = !saving) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete page ${index + 1}")
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ImageFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = page.filter == filter,
                        onClick = { onSetFilter(filter) },
                        enabled = !saving,
                        label = { Text(filter.label) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PageThumbnail(file: File, rotationQuarterTurns: Int) {
    // Decode only the picture, not the turn: rotating the already-decoded bitmap in the layer
    // avoids re-decoding on every Rotate tap and keeps the recycle point tied to this row's life.
    val bitmap by produceState<Bitmap?>(initialValue = null, file.absolutePath) {
        val decoded = withContext(Dispatchers.IO) { decodeThumbnail(file) }
        value = decoded
        // Hold the effect open so the bitmap can be freed exactly when this row leaves the screen
        // or the review list changes, instead of leaving many full-ish pictures to the GC.
        try {
            awaitCancellation()
        } finally {
            decoded?.recycle()
        }
    }
    val quarterTurns = ((rotationQuarterTurns % 4) + 4) % 4
    Box(
        modifier = Modifier
            .size(120.dp)
            .clip(MaterialTheme.shapes.small)
            .background(Color.White),
        contentAlignment = Alignment.Center,
    ) {
        val shown = bitmap
        if (shown != null) {
            Image(
                bitmap = shown.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { rotationZ = 90f * quarterTurns },
            )
        } else {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
    }
}

/** Small enough to scroll smoothly, large enough to recognise a page. */
private const val THUMBNAIL_TARGET_PX = 400

private fun decodeThumbnail(file: File): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    var sample = 1
    if (bounds.outWidth > 0 && bounds.outHeight > 0) {
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        while (longest / (sample * 2) >= THUMBNAIL_TARGET_PX) sample *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeFile(file.absolutePath, options)
}
