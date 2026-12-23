package com.apusapp.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object ApusIcons {
    val Delete: ImageVector by lazy {
        ImageVector.Builder(
            name = "ApusDelete",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // Top handle bar
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Butt,
                strokeLineJoin = StrokeJoin.Miter,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(9.5f, 3.6f)
                horizontalLineTo(14.5f)
            }
            // Lid bar
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Butt,
                strokeLineJoin = StrokeJoin.Miter,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(4f, 6.4f)
                horizontalLineTo(20f)
            }
            // Bin body
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Butt,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(6.5f, 6.4f)
                verticalLineTo(18.8f)
                arcTo(1.2f, 1.2f, 0f, false, false, 7.7f, 20f)
                horizontalLineTo(16.3f)
                arcTo(1.2f, 1.2f, 0f, false, false, 17.5f, 18.8f)
                verticalLineTo(6.4f)
            }
            // Left inner vertical line
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Butt,
                strokeLineJoin = StrokeJoin.Miter,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(10.2f, 10f)
                verticalLineTo(16.4f)
            }
            // Right inner vertical line
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Butt,
                strokeLineJoin = StrokeJoin.Miter,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(13.8f, 10f)
                verticalLineTo(16.4f)
            }
        }.build()
    }

    val DocumentScanner: ImageVector by lazy {
        ImageVector.Builder(
            name = "ApusDocumentScanner",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // Top-left corner bracket
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(3.5f, 8.2f)
                verticalLineTo(6.0f)
                arcTo(2.5f, 2.5f, 0f, false, true, 6.0f, 3.5f)
                horizontalLineTo(8.2f)
            }
            // Top-right corner bracket
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(15.8f, 3.5f)
                horizontalLineTo(18.0f)
                arcTo(2.5f, 2.5f, 0f, false, true, 20.5f, 6.0f)
                verticalLineTo(8.2f)
            }
            // Bottom-left corner bracket
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(3.5f, 15.8f)
                verticalLineTo(18.0f)
                arcTo(2.5f, 2.5f, 0f, false, false, 6.0f, 20.5f)
                horizontalLineTo(8.2f)
            }
            // Bottom-right corner bracket
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(15.8f, 20.5f)
                horizontalLineTo(18.0f)
                arcTo(2.5f, 2.5f, 0f, false, false, 20.5f, 18.0f)
                verticalLineTo(15.8f)
            }
            // Single clean horizontal scan line
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(5.0f, 12.0f)
                horizontalLineTo(19.0f)
            }
        }.build()
    }

    val LockOpen: ImageVector by lazy {
        ImageVector.Builder(
            name = "ApusLockOpen",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // Padlock body
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(7.2f, 9.8f)
                horizontalLineTo(16.8f)
                arcTo(2.0f, 2.0f, 0f, false, true, 18.8f, 11.8f)
                verticalLineTo(18.5f)
                arcTo(2.0f, 2.0f, 0f, false, true, 16.8f, 20.5f)
                horizontalLineTo(7.2f)
                arcTo(2.0f, 2.0f, 0f, false, true, 5.2f, 18.5f)
                verticalLineTo(11.8f)
                arcTo(2.0f, 2.0f, 0f, false, true, 7.2f, 9.8f)
                close()
            }
            // Open shackle anchored on left, opening on right
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(8.5f, 9.8f)
                verticalLineTo(6.8f)
                arcTo(3.5f, 3.5f, 0f, false, true, 15.5f, 6.8f)
            }
            // Keyhole dot in center
            path(
                fill = SolidColor(Color.Black),
                stroke = null,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(12.0f, 13.7f)
                arcTo(1.45f, 1.45f, 0f, true, true, 11.99f, 13.7f)
                close()
            }
        }.build()
    }

    /** Modern Layers icon for Organize PDF category. */
    val CategoryOrganize: ImageVector by lazy {
        ImageVector.Builder(
            name = "ApusCategoryOrganize",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // Top diamond layer
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(12.0f, 3.6f)
                lineTo(20.2f, 8.1f)
                lineTo(12.0f, 12.6f)
                lineTo(3.8f, 8.1f)
                close()
            }
            // Middle layer
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(3.8f, 12.3f)
                lineTo(12.0f, 16.8f)
                lineTo(20.2f, 12.3f)
            }
            // Bottom layer
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(3.8f, 16.3f)
                lineTo(12.0f, 20.8f)
                lineTo(20.2f, 16.3f)
            }
        }.build()
    }

    /** Modern Export/Convert-from-PDF icon: document sheet with outgoing arrow. */
    val CategoryConvertFrom: ImageVector by lazy {
        ImageVector.Builder(
            name = "ApusCategoryConvertFrom",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // Clean open document frame
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(12.0f, 4.2f)
                horizontalLineTo(6.4f)
                arcTo(2.2f, 2.2f, 0f, false, false, 4.2f, 6.4f)
                verticalLineTo(17.6f)
                arcTo(2.2f, 2.2f, 0f, false, false, 6.4f, 19.8f)
                horizontalLineTo(17.6f)
                arcTo(2.2f, 2.2f, 0f, false, false, 19.8f, 17.6f)
                verticalLineTo(12.0f)
            }
            // Outgoing diagonal arrow shaft + head
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(11.5f, 12.5f)
                lineTo(19.6f, 4.4f)
                moveTo(14.8f, 4.2f)
                horizontalLineTo(19.8f)
                verticalLineTo(9.2f)
            }
        }.build()
    }

    /** Modern Import/Convert-to-PDF icon: document sheet with incoming arrow. */
    val CategoryConvertTo: ImageVector by lazy {
        ImageVector.Builder(
            name = "ApusCategoryConvertTo",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // Document frame
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(14.5f, 3.8f)
                horizontalLineTo(7.0f)
                arcTo(2.2f, 2.2f, 0f, false, false, 4.8f, 6.0f)
                verticalLineTo(18.0f)
                arcTo(2.2f, 2.2f, 0f, false, false, 7.0f, 20.2f)
                horizontalLineTo(17.0f)
                arcTo(2.2f, 2.2f, 0f, false, false, 19.2f, 18.0f)
                verticalLineTo(8.5f)
                close()
            }
            // Folded corner
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(14.2f, 3.8f)
                verticalLineTo(8.8f)
                horizontalLineTo(19.2f)
            }
            // Incoming crisp arrow inside document
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(12.0f, 11.2f)
                verticalLineTo(16.6f)
                moveTo(9.4f, 14.2f)
                lineTo(12.0f, 16.8f)
                lineTo(14.6f, 14.2f)
            }
        }.build()
    }

    /** Modern Shield-Check icon for PDF Security category. */
    val CategorySecurity: ImageVector by lazy {
        ImageVector.Builder(
            name = "ApusCategorySecurity",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // Sleek shield contour
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(12.0f, 3.4f)
                lineTo(19.2f, 6.2f)
                verticalLineTo(11.6f)
                curveTo(19.2f, 16.1f, 16.1f, 19.6f, 12.0f, 20.8f)
                curveTo(7.9f, 19.6f, 4.8f, 16.1f, 4.8f, 11.6f)
                verticalLineTo(6.2f)
                close()
            }
            // Crisp checkmark inside
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(9.1f, 12.0f)
                lineTo(11.1f, 14.0f)
                lineTo(15.1f, 10.0f)
            }
        }.build()
    }

    /** Modern History Clock icon for Clear Recent Files (clean arc, arrow, and hands without cross). */
    val ClearRecent: ImageVector by lazy {
        ImageVector.Builder(
            name = "ApusClearRecent",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // Smooth history arc centered at (12, 12)
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(4.96f, 7.80f)
                arcTo(8.2f, 8.2f, 0f, true, true, 4.90f, 16.10f)
            }
            // Counter-clockwise history arrowhead at top-left
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(4.96f, 4.50f)
                verticalLineTo(7.80f)
                horizontalLineTo(8.26f)
            }
            // Centered crisp clock hands
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(12.0f, 7.6f)
                verticalLineTo(12.0f)
                lineTo(15.2f, 13.8f)
            }
        }.build()
    }

    /** Modern Shield-Keyhole icon for Private Vault. */
    val PrivateVault: ImageVector by lazy {
        ImageVector.Builder(
            name = "ApusPrivateVault",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // Sleek architectural shield contour
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(12.0f, 3.3f)
                lineTo(19.3f, 6.2f)
                verticalLineTo(11.6f)
                curveTo(19.3f, 16.2f, 16.1f, 19.7f, 12.0f, 20.9f)
                curveTo(7.9f, 19.7f, 4.7f, 16.2f, 4.7f, 11.6f)
                verticalLineTo(6.2f)
                close()
            }
            // Keyhole circular head
            path(
                fill = SolidColor(Color.Black),
                stroke = null,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(12.0f, 8.65f)
                arcTo(1.75f, 1.75f, 0f, true, true, 11.99f, 8.65f)
                close()
            }
            // Crisp vertical keyhole slot
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(12.0f, 11.3f)
                verticalLineTo(14.9f)
            }
        }.build()
    }
}
