package msh.onechat.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

private fun icon(name: String, build: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black), pathBuilder = build)
    }.build()

val IconPlay: ImageVector = icon("play") {
    moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close()
}

val IconPause: ImageVector = icon("pause") {
    moveTo(6f, 5f); lineTo(10f, 5f); lineTo(10f, 19f); lineTo(6f, 19f); close()
    moveTo(14f, 5f); lineTo(18f, 5f); lineTo(18f, 19f); lineTo(14f, 19f); close()
}

val IconStop: ImageVector = icon("stop") {
    moveTo(6f, 6f); lineTo(18f, 6f); lineTo(18f, 18f); lineTo(6f, 18f); close()
}

val IconClose: ImageVector = icon("close") {
    moveTo(5.7f, 4.3f); lineTo(12f, 10.6f); lineTo(18.3f, 4.3f); lineTo(19.7f, 5.7f)
    lineTo(13.4f, 12f); lineTo(19.7f, 18.3f); lineTo(18.3f, 19.7f); lineTo(12f, 13.4f)
    lineTo(5.7f, 19.7f); lineTo(4.3f, 18.3f); lineTo(10.6f, 12f); lineTo(4.3f, 5.7f); close()
}

/** Camera body with a lens hole. */
val IconCamera: ImageVector = ImageVector.Builder("camera", 24.dp, 24.dp, 24f, 24f).apply {
    path(fill = SolidColor(Color.Black), pathFillType = androidx.compose.ui.graphics.PathFillType.EvenOdd) {
        moveTo(4f, 7f); lineTo(8f, 7f); lineTo(9.5f, 5f); lineTo(14.5f, 5f); lineTo(16f, 7f); lineTo(20f, 7f)
        lineTo(20f, 19f); lineTo(4f, 19f); close()
        moveTo(12f, 9f); curveTo(9.8f, 9f, 8f, 10.8f, 8f, 13f); curveTo(8f, 15.2f, 9.8f, 17f, 12f, 17f)
        curveTo(14.2f, 17f, 16f, 15.2f, 16f, 13f); curveTo(16f, 10.8f, 14.2f, 9f, 12f, 9f); close()
    }
}.build()
