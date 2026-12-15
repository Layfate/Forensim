package com.forensim.app.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * "3D" inside two turning arrows, for the Simulate button. Drawn as round-ended strokes on one true
 * circle, so the ring stays smooth at any size (Material's 3d_rotation has wedge-shaped, broken arcs).
 */
val Rotate3dIcon: ImageVector by lazy {
    ImageVector.Builder("forensim.rotate-3d", 24.dp, 24.dp, 24f, 24f).apply {
        listOf(
            // The ring: two arcs of the same circle, each ending in an arrowhead.
            "M 2.49 10.66 A 9.6 9.6 0 0 1 19.56 6.09 M 16.77 6.14 L 19.56 6.09 L 19.52 3.29" to 1.5f,
            "M 21.51 13.34 A 9.6 9.6 0 0 1 4.44 17.91 M 7.23 17.86 L 4.44 17.91 L 4.48 20.71" to 1.5f,
            // 3
            "M 7.1 9.1 H 9.3 A 1.45 1.45 0 0 1 9.3 12 H 8.3 M 9.3 12 A 1.45 1.45 0 0 1 9.3 14.9 H 7.1" to 1.6f,
            // D
            "M 13.4 9.1 H 14.2 A 2.9 2.9 0 0 1 14.2 14.9 H 13.4 Z" to 1.6f,
        ).forEach { (d, width) ->
            addPath(addPathNodes(d), stroke = SolidColor(Color.Black), strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }
    }.build()
}
