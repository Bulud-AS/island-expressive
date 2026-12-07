package jp.bulud.island

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke

internal val NavigationManeuver.directionLabel: String?
    get() = when (this) {
        NavigationManeuver.TurnLeft -> "左折"
        NavigationManeuver.TurnRight -> "右折"
        NavigationManeuver.SlightLeft -> "斜め左"
        NavigationManeuver.SlightRight -> "斜め右"
        NavigationManeuver.UTurn -> "Uターン"
        NavigationManeuver.Straight -> "直進"
        else -> null
    }

internal val NavigationManeuver.directionLabelRes: Int?
    get() = when (this) {
        NavigationManeuver.TurnLeft -> R.string.nav_turn_left
        NavigationManeuver.TurnRight -> R.string.nav_turn_right
        NavigationManeuver.SlightLeft -> R.string.nav_slight_left
        NavigationManeuver.SlightRight -> R.string.nav_slight_right
        NavigationManeuver.UTurn -> R.string.nav_u_turn
        NavigationManeuver.Straight -> R.string.nav_straight
        else -> null
    }

@Composable
internal fun NavigationDirectionIcon(direction: NavigationManeuver, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val mirrored = direction == NavigationManeuver.TurnRight || direction == NavigationManeuver.SlightRight
        fun x(value: Float) = size.width * if (mirrored) 1f - value else value
        fun y(value: Float) = size.height * value
        val path = Path()
        fun move(horizontal: Float, vertical: Float) = path.moveTo(x(horizontal), y(vertical))
        fun line(horizontal: Float, vertical: Float) = path.lineTo(x(horizontal), y(vertical))
        when (direction) {
            NavigationManeuver.TurnLeft, NavigationManeuver.TurnRight -> {
                move(0.71f, 0.86f)
                line(0.71f, 0.52f)
                path.quadraticTo(x(0.71f), y(0.34f), x(0.51f), y(0.34f))
                line(0.17f, 0.34f)
                move(0.37f, 0.15f)
                line(0.17f, 0.34f)
                line(0.37f, 0.53f)
            }
            NavigationManeuver.SlightLeft, NavigationManeuver.SlightRight -> {
                move(0.72f, 0.86f)
                line(0.72f, 0.7f)
                path.quadraticTo(x(0.72f), y(0.61f), x(0.62f), y(0.51f))
                line(0.24f, 0.16f)
                move(0.24f, 0.44f)
                line(0.24f, 0.16f)
                line(0.52f, 0.16f)
            }
            NavigationManeuver.UTurn -> {
                move(0.74f, 0.86f)
                line(0.74f, 0.38f)
                path.cubicTo(x(0.74f), y(0.08f), x(0.29f), y(0.08f), x(0.29f), y(0.38f))
                line(0.29f, 0.73f)
                move(0.11f, 0.55f)
                line(0.29f, 0.73f)
                line(0.47f, 0.55f)
            }
            NavigationManeuver.Straight -> {
                move(0.5f, 0.85f)
                line(0.5f, 0.17f)
                move(0.28f, 0.39f)
                line(0.5f, 0.17f)
                line(0.72f, 0.39f)
            }
            else -> return@Canvas
        }
        drawPath(path, color, style = Stroke(
            width = size.minDimension * 0.13f,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        ))
    }
}
