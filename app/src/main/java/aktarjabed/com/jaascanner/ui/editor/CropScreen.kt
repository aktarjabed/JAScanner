package aktarjabed.com.jaascanner.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import aktarjabed.com.jaascanner.core.CropHandle
import aktarjabed.com.jaascanner.core.CropRect
import aktarjabed.com.jaascanner.pdf.PdfPageSource
import aktarjabed.com.jaascanner.ui.components.PageView

/** A touch this close to a handle (in page fractions) grabs it instead of moving the box. */
private const val HANDLE_HIT_TOLERANCE = 0.055f

/**
 * Full-screen visual crop editor for one page. The page is drawn exactly as the editor shows it,
 * so /Rotate is already applied; the rectangle stays in displayed coordinates and PdfTools
 * maps it back to the unrotated PDF when the user applies it.
 */
@Composable
fun CropScreen(
    source: PdfPageSource,
    page: Int,
    onCancel: () -> Unit,
    onApply: (CropRect) -> Unit,
) {
    var rect by remember(source, page) { mutableStateOf(CropRect()) }
    var activeHandle by remember { mutableStateOf<CropHandle?>(null) }
    BackHandler(onBack = onCancel)

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Crop page ${page + 1}",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { rect = CropRect() }) { Text("Reset") }
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val aspect = source.heightOverWidth(page)
                    val availableRatio = if (maxWidth.value > 0f) maxHeight / maxWidth else aspect
                    val pageWidth = if (aspect > availableRatio) maxHeight / aspect else maxWidth
                    PageView(source = source, index = page, width = pageWidth, night = false) {
                        CropOverlay(
                            rect = rect,
                            activeHandle = activeHandle,
                            onHit = { x, y -> rect.hitTest(x, y, HANDLE_HIT_TOLERANCE) },
                            onDrag = { handle, dx, dy ->
                                rect = rect.withHandle(handle, dx, dy)
                            },
                            onActive = { activeHandle = it },
                        )
                    }
                }
            }
            Text(
                "Drag the corners or edges to choose what stays. The shaded area is removed when you apply.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onCancel) { Text("Cancel") }
                Button(
                    onClick = { onApply(rect) },
                    enabled = rect.isUsable(),
                    modifier = Modifier.padding(start = 8.dp),
                ) { Text("Apply crop") }
            }
        }
    }
}

@Composable
private fun CropOverlay(
    rect: CropRect,
    activeHandle: CropHandle?,
    onHit: (Float, Float) -> CropHandle?,
    onDrag: (CropHandle, Float, Float) -> Unit,
    onActive: (CropHandle?) -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                var handle: CropHandle? = null
                fun x(offset: Offset) = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                fun y(offset: Offset) = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                detectDragGestures(
                    onDragStart = { offset ->
                        handle = onHit(x(offset), y(offset))
                        onActive(handle)
                    },
                    onDrag = { change, drag ->
                        val grabbed = handle ?: return@detectDragGestures
                        change.consume()
                        onDrag(
                            grabbed,
                            drag.x / size.width.coerceAtLeast(1),
                            drag.y / size.height.coerceAtLeast(1),
                        )
                    },
                    onDragEnd = {
                        handle = null
                        onActive(null)
                    },
                    onDragCancel = {
                        handle = null
                        onActive(null)
                    },
                )
            },
    ) {
        drawCropOverlay(rect, activeHandle, accent)
    }
}

/** Shades the four areas outside the crop, then draws the frame and its grab dots. */
private fun DrawScope.drawCropOverlay(rect: CropRect, activeHandle: CropHandle?, accent: Color) {
    val l = rect.left * size.width
    val t = rect.top * size.height
    val r = rect.right * size.width
    val b = rect.bottom * size.height
    val dim = Color.Black.copy(alpha = 0.55f)

    drawRect(dim, Offset.Zero, Size(size.width, t))
    drawRect(dim, Offset(0f, b), Size(size.width, (size.height - b).coerceAtLeast(0f)))
    drawRect(dim, Offset(0f, t), Size(l, (b - t).coerceAtLeast(0f)))
    drawRect(dim, Offset(r, t), Size((size.width - r).coerceAtLeast(0f), (b - t).coerceAtLeast(0f)))

    val frame = Size((r - l).coerceAtLeast(1f), (b - t).coerceAtLeast(1f))
    drawRect(Color.Black.copy(alpha = 0.75f), Offset(l, t), frame, style = Stroke(width = 3.dp.toPx()))
    drawRect(Color.White, Offset(l, t), frame, style = Stroke(width = 1.5.dp.toPx()))

    val radius = 7.dp.toPx()
    val middleX = (l + r) / 2f
    val middleY = (t + b) / 2f
    val handles = listOf(
        CropHandle.TopLeft to Offset(l, t),
        CropHandle.Top to Offset(middleX, t),
        CropHandle.TopRight to Offset(r, t),
        CropHandle.Right to Offset(r, middleY),
        CropHandle.BottomRight to Offset(r, b),
        CropHandle.Bottom to Offset(middleX, b),
        CropHandle.BottomLeft to Offset(l, b),
        CropHandle.Left to Offset(l, middleY),
    )
    for ((handle, center) in handles) {
        drawCircle(Color.Black.copy(alpha = 0.55f), radius = radius + 1.5.dp.toPx(), center = center)
        drawCircle(if (handle == activeHandle) accent else Color.White, radius = radius, center = center)
    }
}
