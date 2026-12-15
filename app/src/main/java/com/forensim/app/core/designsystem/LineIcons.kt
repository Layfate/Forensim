package com.forensim.app.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Minimal outline icons for the Home quick actions: one thin, round-ended line, no fills. From
 * Lucide (ISC, see assets/licenses/lucide-icons.txt); [ArCube] is Lucide's scan corners round a cube.
 */
object LineIcons {
    val Flask: ImageVector by lazy {
        lineIcon("lucide.flask-conical",
            "M 14 2 V 8 A 2 2 0 0 0 14.245 8.96 L 19.755 19.04 A 2 2 0 0 1 18 22 H 6 A 2 2 0 0 1 4.245 19.04 L 9.755 8.96 A 2 2 0 0 0 10 8 V 2",
            "M 8.5 2 H 15.5",
            "M 6.453 15 H 17.547")
    }
    val ArCube: ImageVector by lazy {
        lineIcon("forensim.ar-cube",
            "M 3 7 V 5 A 2 2 0 0 1 5 3 H 7",
            "M 17 3 H 19 A 2 2 0 0 1 21 5 V 7",
            "M 21 17 V 19 A 2 2 0 0 1 19 21 H 17",
            "M 7 21 H 5 A 2 2 0 0 1 3 19 V 17",
            "M 12 7 L 16.3 9.5 V 14.5 L 12 17 L 7.7 14.5 V 9.5 Z",
            "M 7.7 9.5 L 12 12 L 16.3 9.5",
            "M 12 12 V 17")
    }
    val Bot: ImageVector by lazy {
        lineIcon("lucide.bot",
            "M 12 8 V 4 H 8",
            "M 6 8 H 18 A 2 2 0 0 1 20 10 V 18 A 2 2 0 0 1 18 20 H 6 A 2 2 0 0 1 4 18 V 10 A 2 2 0 0 1 6 8 Z",
            "M 2 14 H 4",
            "M 20 14 H 22",
            "M 9 13 V 15",
            "M 15 13 V 15")
    }

    private fun lineIcon(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach {
                addPath(addPathNodes(it), stroke = SolidColor(Color.Black), strokeLineWidth = 1.75f,
                    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
            }
        }.build()
}
