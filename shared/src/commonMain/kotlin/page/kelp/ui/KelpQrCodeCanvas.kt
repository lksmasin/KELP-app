package page.kelp.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Pure boolean QR code matrix (width == height == size).
 */
data class QrMatrix(
    val size: Int,
    val bits: BooleanArray
) {
    fun get(x: Int, y: Int): Boolean =
        if (x in 0 until size && y in 0 until size) bits[y * size + x] else false

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is QrMatrix) return false
        return size == other.size && bits.contentEquals(other.bits)
    }

    override fun hashCode(): Int = 31 * size + bits.contentHashCode()
}

expect fun encodeQrMatrix(content: String): QrMatrix?

/**
 * Resolution-independent Compose Canvas QR code renderer with a clean quiet zone,
 * ideal for crisp scanning on 4K Android TV, HiDPI Desktop, and Android Mobile OLED displays.
 */
@Composable
fun KelpQrCodeCanvas(
    content: String,
    size: Dp = 188.dp,
    modifier: Modifier = Modifier,
    quietZonePadding: Dp = 12.dp,
    cornerRadius: Dp = 12.dp
) {
    val matrix = remember(content) {
        if (content.isBlank()) null else encodeQrMatrix(content)
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(Color.White)
            .padding(quietZonePadding),
        contentAlignment = Alignment.Center
    ) {
        if (matrix != null && matrix.size > 0) {
            Canvas(modifier = Modifier.size(size - quietZonePadding * 2)) {
                val cellSize = this.size.minDimension / matrix.size.toFloat()
                // Add slight overlap (0.5px) to eliminate subpixel seams on fractional HiDPI scales
                val drawCell = cellSize + 0.4f
                for (y in 0 until matrix.size) {
                    for (x in 0 until matrix.size) {
                        if (matrix.get(x, y)) {
                            drawRect(
                                color = Color.Black,
                                topLeft = Offset(x * cellSize, y * cellSize),
                                size = Size(drawCell, drawCell)
                            )
                        }
                    }
                }
            }
        }
    }
}
