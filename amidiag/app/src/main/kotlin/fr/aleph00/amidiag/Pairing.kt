package fr.aleph00.amidiag

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter

internal fun validPin(pin: String) = pin.matches(Regex("SHA256:[A-Za-z0-9+/]{42}[AEIMQUYcgkosw048]"))

internal fun qrPixels(text: String, size: Int): IntArray {
    val code = QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, size, size)
    require(code.width == size)
    return IntArray(size * size) { if (code[it % size, it / size]) 0xff000000.toInt() else -1 }
}

internal fun readQr(pixels: IntArray, w: Int, h: Int): String? = runCatching {
    val source = RGBLuminanceSource(w, h, pixels)
    QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
}.getOrNull()
