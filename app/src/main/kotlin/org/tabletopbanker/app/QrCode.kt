package org.tabletopbanker.app

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

/** Draws [text] as a QR code, [size] pixels wide. */
fun qrCode(text: String, size: Int): Bitmap {
    val code = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val pixels = IntArray(code.width * code.height) { index ->
        if (code[index % code.width, index / code.width]) Color.BLACK else Color.WHITE
    }
    return Bitmap.createBitmap(pixels, code.width, code.height, Bitmap.Config.RGB_565)
}
