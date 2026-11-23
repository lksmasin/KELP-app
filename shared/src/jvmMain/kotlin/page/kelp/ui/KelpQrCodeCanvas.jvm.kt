package page.kelp.ui

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

actual fun encodeQrMatrix(content: String): QrMatrix? = runCatching {
    val hints = mapOf(
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        EncodeHintType.MARGIN to 0,
        EncodeHintType.CHARACTER_SET to "UTF-8"
    )
    val bitMatrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints)
    val width = bitMatrix.width
    val height = bitMatrix.height
    val dim = maxOf(width, height)
    val bits = BooleanArray(dim * dim)
    for (y in 0 until height) {
        for (x in 0 until width) {
            bits[y * dim + x] = bitMatrix.get(x, y)
        }
    }
    QrMatrix(size = dim, bits = bits)
}.getOrNull()
