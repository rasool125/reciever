package com.example.casting_receiver.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

@Composable
fun QrCode(
    content: String,
    modifier: Modifier = Modifier,
    foreground: Color = Color.Black,
    background: Color = Color.White,
) {
    val matrix: BitMatrix? = remember(content) {
        try {
            QRCodeWriter().encode(
                content,
                BarcodeFormat.QR_CODE,
                0,
                0,
                mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
            )
        } catch (e: WriterException) {
            null
        }
    }
    Canvas(modifier) {
        drawRect(background)
        val m = matrix ?: return@Canvas
        val cell = minOf(size.width / m.width, size.height / m.height)
        val offsetX = (size.width - cell * m.width) / 2
        val offsetY = (size.height - cell * m.height) / 2
        for (y in 0 until m.height) {
            var x = 0
            while (x < m.width) {
                if (m[x, y]) {
                    var end = x
                    while (end + 1 < m.width && m[end + 1, y]) end++
                    drawRect(
                        foreground,
                        topLeft = Offset(offsetX + x * cell, offsetY + y * cell),
                        size = Size((end - x + 1) * cell + 0.5f, cell + 0.5f),
                    )
                    x = end + 1
                } else x++
            }
        }
    }
}
