package org.tabletopbanker.server

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.qrcode.QRCodeWriter

/** Draws [text] as a QR code. Returns null if it is too long for one. The quiet border around it is part of the picture, because scanners need it. */
internal fun qrCode(text: String): String? {
    val code = try {
        QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 3))
    } catch (_: WriterException) {
        return null
    }
    val path = buildString {
        for (y in 0 until code.height) for (x in 0 until code.width) if (code[x, y]) append("M$x ${y}h1v1h-1z")
    }
    return """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${code.width} ${code.height}" shape-rendering="crispEdges">""" +
        """<path fill="#fff" d="M0 0h${code.width}v${code.height}H0z"/><path d="$path"/></svg>"""
}
