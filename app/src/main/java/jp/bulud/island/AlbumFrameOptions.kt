@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package jp.bulud.island

import androidx.compose.ui.res.stringResource

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

internal enum class AlbumFrameShape(val id: String, val label: Int) {
    Default("default", R.string.standard),
    Circle("circle", R.string.shape_circle),
    Square("square", R.string.shape_rounded),
    Slanted("slanted", R.string.shape_slant),
    Arch("arch", R.string.shape_arch),
    Gem("gem", R.string.shape_gem),
    Clover4("clover4", R.string.shape_clover4),
    Clover8("clover8", R.string.shape_clover8),
    Cookie4("cookie4", R.string.shape_cookie4),
    Cookie6("cookie6", R.string.shape_cookie6),
    Cookie9("cookie9", R.string.shape_cookie9),
    Cookie12("cookie12", R.string.shape_cookie12),
    Sunny("sunny", R.string.shape_sunny),
    SoftBurst("soft_burst", R.string.shape_burst),
    Flower("flower", R.string.shape_flower),
    Puffy("puffy", R.string.shape_puffy),
    Heart("heart", R.string.shape_heart),
    PixelCircle("pixel_circle", R.string.shape_pixel);

    fun polygon(): RoundedPolygon? = when (this) {
        Default -> null
        Circle -> MaterialShapes.Circle
        Square -> MaterialShapes.Square
        Slanted -> MaterialShapes.Slanted
        Arch -> MaterialShapes.Arch
        Gem -> MaterialShapes.Gem
        Clover4 -> MaterialShapes.Clover4Leaf
        Clover8 -> MaterialShapes.Clover8Leaf
        Cookie4 -> MaterialShapes.Cookie4Sided
        Cookie6 -> MaterialShapes.Cookie6Sided
        Cookie9 -> MaterialShapes.Cookie9Sided
        Cookie12 -> MaterialShapes.Cookie12Sided
        Sunny -> MaterialShapes.Sunny
        SoftBurst -> MaterialShapes.SoftBurst
        Flower -> MaterialShapes.Flower
        Puffy -> MaterialShapes.Puffy
        Heart -> MaterialShapes.Heart
        PixelCircle -> MaterialShapes.PixelCircle
    }

    companion object {
        fun fromId(id: String?): AlbumFrameShape = entries.firstOrNull { it.id == id } ?: Default
    }
}

internal data class AlbumFrameOptions(
    val shape: AlbumFrameShape = AlbumFrameShape.Default,
    val scale: Float = DEFAULT_SCALE,
    val rotation: Float = 0f,
    val spinEnabled: Boolean = false,
    val spinSpeed: Float = DEFAULT_SPIN_SPEED,
    val rotateArtwork: Boolean = false,
    val coverBackground: Boolean = false,
    val skipFill: Boolean = false,
) {
    companion object {
        const val KEY_SKIP_FILL = "music_skip_fill"
        const val KEY_BACKGROUND = "album_cover_background"
        const val KEY_SHAPE = "album_shape"
        const val KEY_SCALE = "album_scale"
        const val KEY_ROTATION = "album_rotation"
        const val KEY_SPIN_ENABLED = "album_spin_enabled"
        const val KEY_SPIN_SPEED = "album_spin_speed"
        const val KEY_ROTATE_ARTWORK = "album_rotate_artwork"
        const val DEFAULT_SCALE = 1.2f
        const val DEFAULT_SPIN_SPEED = 18f

        fun from(prefs: SharedPreferences): AlbumFrameOptions {
            val savedSpeed = prefs.getFloat(KEY_SPIN_SPEED, DEFAULT_SPIN_SPEED)
            val enabled = when {
                prefs.contains(KEY_SPIN_ENABLED) -> prefs.getBoolean(KEY_SPIN_ENABLED, false)
                prefs.contains(KEY_SPIN_SPEED) -> savedSpeed > 0.5f
                else -> false
            }
            return AlbumFrameOptions(
                skipFill = prefs.getBoolean(KEY_SKIP_FILL, false),
                coverBackground = prefs.getBoolean(KEY_BACKGROUND, false),
                shape = AlbumFrameShape.fromId(prefs.getString(KEY_SHAPE, AlbumFrameShape.Default.id)),
                scale = prefs.getFloat(KEY_SCALE, DEFAULT_SCALE).coerceIn(0.9f, 1.4f),
                rotation = prefs.getFloat(KEY_ROTATION, 0f).coerceIn(0f, 360f),
                spinEnabled = enabled,
                spinSpeed = (if (savedSpeed < 4f) DEFAULT_SPIN_SPEED else savedSpeed).coerceIn(4f, 60f),
                rotateArtwork = prefs.getBoolean(KEY_ROTATE_ARTWORK, false),
            )
        }
    }
}

internal object AlbumFramePreferences {
    private val mutable = MutableStateFlow(AlbumFrameOptions())
    val options: StateFlow<AlbumFrameOptions> = mutable
    private var prefs: SharedPreferences? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { shared, _ ->
        mutable.value = AlbumFrameOptions.from(shared)
    }

    fun bind(context: Context) {
        if (prefs != null) return
        val shared = context.applicationContext.getSharedPreferences("island", Context.MODE_PRIVATE)
        prefs = shared
        mutable.value = AlbumFrameOptions.from(shared)
        shared.registerOnSharedPreferenceChangeListener(listener)
    }

    fun update(shared: SharedPreferences, transform: (AlbumFrameOptions) -> AlbumFrameOptions) {
        val next = transform(AlbumFrameOptions.from(shared))
        shared.edit()
            .putBoolean(AlbumFrameOptions.KEY_SKIP_FILL, next.skipFill)
            .putBoolean(AlbumFrameOptions.KEY_BACKGROUND, next.coverBackground)
            .putString(AlbumFrameOptions.KEY_SHAPE, next.shape.id)
            .putFloat(AlbumFrameOptions.KEY_SCALE, next.scale)
            .putFloat(AlbumFrameOptions.KEY_ROTATION, next.rotation)
            .putBoolean(AlbumFrameOptions.KEY_SPIN_ENABLED, next.spinEnabled)
            .putFloat(AlbumFrameOptions.KEY_SPIN_SPEED, next.spinSpeed)
            .putBoolean(AlbumFrameOptions.KEY_ROTATE_ARTWORK, next.rotateArtwork)
            .apply()
        mutable.value = next
    }

    fun reset(shared: SharedPreferences) {
        val defaults = AlbumFrameOptions()
        shared.edit()
            .putBoolean(AlbumFrameOptions.KEY_SKIP_FILL, defaults.skipFill)
            .putBoolean(AlbumFrameOptions.KEY_BACKGROUND, defaults.coverBackground)
            .putString(AlbumFrameOptions.KEY_SHAPE, defaults.shape.id)
            .putFloat(AlbumFrameOptions.KEY_SCALE, defaults.scale)
            .putFloat(AlbumFrameOptions.KEY_ROTATION, defaults.rotation)
            .putBoolean(AlbumFrameOptions.KEY_SPIN_ENABLED, defaults.spinEnabled)
            .putFloat(AlbumFrameOptions.KEY_SPIN_SPEED, defaults.spinSpeed)
            .putBoolean(AlbumFrameOptions.KEY_ROTATE_ARTWORK, defaults.rotateArtwork)
            .apply()
        mutable.value = defaults
    }
}

@Composable
internal fun rememberAlbumFrameShape(frameShape: AlbumFrameShape): Shape? {
    val polygon = frameShape.polygon() ?: return null
    return polygon.toShape()
}

@Composable
internal fun rememberAlbumSpinAngle(
    options: AlbumFrameOptions,
    playing: Boolean,
    reduced: Boolean,
): State<Float> {
    val spinAngle = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(options.spinEnabled, options.spinSpeed, playing, reduced) {
        if (!options.spinEnabled) {
            spinAngle.floatValue = 0f
            return@LaunchedEffect
        }
        if (options.spinSpeed <= 0.1f || !playing || reduced) return@LaunchedEffect
        var lastNanos = 0L
        while (isActive) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
                    spinAngle.floatValue = (spinAngle.floatValue + options.spinSpeed * dt) % 360f
                }
                lastNanos = frameNanos
            }
        }
    }
    return spinAngle
}

@Composable
internal fun AlbumArtworkFrame(
    artwork: Bitmap?,
    options: AlbumFrameOptions,
    playing: Boolean,
    reduced: Boolean,
    modifier: Modifier = Modifier,
    morph: Float = 1f,
    morphProvider: (() -> Float)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    placeholderTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    sharedSpinAngle: State<Float>? = null,
) {
    val customShape = rememberAlbumFrameShape(options.shape)
    val spinAngleState = sharedSpinAngle ?: rememberAlbumSpinAngle(options, playing, reduced)

    Box(
        modifier = modifier
            .graphicsLayer {
                val totalAngle = (options.rotation + spinAngleState.value) % 360f
                val currentMorph = morphProvider?.invoke() ?: morph
                rotationZ = totalAngle
                shape = customShape ?: RoundedCornerShape(size.minDimension * (0.5f - 0.38f * currentMorph))
                clip = true
            }
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (!(options.spinEnabled && options.rotateArtwork)) {
                        rotationZ = -((options.rotation + spinAngleState.value) % 360f)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(
                targetState = artwork,
                animationSpec = if (reduced) snap() else tween(400),
                label = "artwork",
            ) { image ->
                if (image != null) {
                    Image(
                        image.asImageBitmap(),
                        stringResource(R.string.album_art),
                        Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            Symbols.MusicNote,
                            null,
                            Modifier.fillMaxSize(0.54f),
                            tint = placeholderTint,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun AlbumFrameSettingsPanel(
    state: IslandState,
    prefs: SharedPreferences,
    reduced: Boolean,
) {
    val options by AlbumFramePreferences.options.collectAsState()
    val scheme = MaterialTheme.colorScheme
    val previewSpin = rememberAlbumSpinAngle(options, playing = state.playing || options.spinEnabled, reduced = reduced)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(
            title = stringResource(R.string.album_frame),
            trailing = {
                TextButton(
                    onClick = { AlbumFramePreferences.reset(prefs) },
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                ) {
                    Text(stringResource(R.string.reset_defaults), style = MaterialTheme.typography.labelMediumEmphasized)
                }
            },
        )
        SegmentedSwitchItem(
            title = stringResource(R.string.cover_background),
            description = stringResource(R.string.cover_background_hint),
            checked = options.coverBackground,
            onCheckedChange = { enabled -> AlbumFramePreferences.update(prefs) { it.copy(coverBackground = enabled) } },
            index = 0, count = 2, icon = Symbols.Album,
        )
        SegmentedSwitchItem(
            title = stringResource(R.string.music_skip_fill), description = "",
            checked = options.skipFill,
            onCheckedChange = { enabled -> AlbumFramePreferences.update(prefs) { it.copy(skipFill = enabled) } },
            index = 1, count = 2, icon = Symbols.SkipNext,
        )
        val itemCount = if (options.spinEnabled) 6 else 4
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SegmentedSurface(index = 0, count = itemCount) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                        shape = RoundedCornerShape(24.dp),
                        color = Color(0xFF0E0E0E),
                        contentColor = Color(0xFFF2F2F2),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                AlbumArtworkFrame(
                                    artwork = state.artwork,
                                    options = options,
                                    playing = state.playing || options.spinEnabled,
                                    reduced = reduced,
                                    modifier = Modifier.size((46f * options.scale).dp),
                                    containerColor = Color(0xFF262626),
                                    placeholderTint = Color(0xFFB5B5B5),
                                    sharedSpinAngle = previewSpin,
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        stringResource(options.shape.label),
                                        style = MaterialTheme.typography.titleMediumEmphasized,
                                        color = Color(0xFFF5F5F5),
                                    )
                                    Text(
                                        "${(options.scale * 100).roundToInt()}% · ${options.rotation.roundToInt()}°",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = Color(0xFFA8A8A8),
                                    )
                                }
                            }
                            // Mini Compact Pill Preview (100% fixed size, shared shape & rotation)
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color(0xFF1F1F1F),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    AlbumArtworkFrame(
                                        artwork = state.artwork,
                                        options = options.copy(scale = 1f),
                                        playing = state.playing || options.spinEnabled,
                                        reduced = reduced,
                                        modifier = Modifier.size(24.dp),
                                        containerColor = Color(0xFF333333),
                                        placeholderTint = Color(0xFFB5B5B5),
                                        sharedSpinAngle = previewSpin,
                                    )
                                    Icon(
                                        Symbols.GraphicEq,
                                        null,
                                        Modifier.size(18.dp),
                                        tint = Color(0xFFE0E0E0),
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AlbumFrameShape.entries.forEach { item ->
                            val selected = options.shape == item
                            val bg by animateColorAsState(
                                if (selected) scheme.primary else scheme.surfaceContainerHigh,
                                animationSpec = expressiveEffectsSpec(),
                                label = "shapeChipBg",
                            )
                            val fg by animateColorAsState(
                                if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                                animationSpec = expressiveEffectsSpec(),
                                label = "shapeChipFg",
                            )
                            val previewShape = rememberAlbumFrameShape(item) ?: RoundedCornerShape(10.dp)
                            Column(
                                modifier = Modifier
                                    .width(66.dp)
                                    .clip(RoundedCornerShape(if (selected) 20.dp else 14.dp))
                                    .background(bg)
                                    .clickable(role = Role.RadioButton) {
                                        AlbumFramePreferences.update(prefs) { it.copy(shape = item) }
                                    }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(previewShape)
                                        .background(if (selected) scheme.onPrimary else scheme.onSurfaceVariant.copy(alpha = 0.72f)),
                                )
                                Text(
                                    stringResource(item.label),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = fg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            SegmentedSliderItem(
                label = stringResource(R.string.expanded_art_size),
                value = options.scale,
                range = 0.9f..1.4f,
                onValueChange = { value -> AlbumFramePreferences.update(prefs) { it.copy(scale = value) } },
                index = 1,
                count = itemCount,
                valueLabel = "${(options.scale * 100).roundToInt()}%",
            )

            SegmentedSliderItem(
                label = stringResource(R.string.frame_angle),
                value = options.rotation,
                range = 0f..360f,
                onValueChange = { value -> AlbumFramePreferences.update(prefs) { it.copy(rotation = value) } },
                index = 2,
                count = itemCount,
                valueLabel = "${options.rotation.roundToInt()}°",
            )

            SegmentedSwitchItem(
                title = stringResource(R.string.rotation),
                description = "",
                checked = options.spinEnabled,
                onCheckedChange = { checked -> AlbumFramePreferences.update(prefs) { it.copy(spinEnabled = checked) } },
                index = 3,
                count = itemCount,
                icon = Symbols.Album,
            )

            AnimatedVisibility(
                visible = options.spinEnabled,
                enter = if (reduced) fadeIn(snap()) else fadeIn(expressiveEffectsSpec()) + expandVertically(expressiveSpatialSpec()),
                exit = if (reduced) fadeOut(snap()) else fadeOut(expressiveEffectsSpec()) + shrinkVertically(expressiveSpatialSpec()),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SegmentedSliderItem(
                        label = stringResource(R.string.playback_rotation_speed),
                        value = options.spinSpeed,
                        range = 4f..60f,
                        onValueChange = { value -> AlbumFramePreferences.update(prefs) { it.copy(spinSpeed = value) } },
                        index = 4,
                        count = 6,
                        valueLabel = stringResource(R.string.degrees_per_second, options.spinSpeed.roundToInt()),
                    )

                    SegmentedSwitchItem(
                        title = stringResource(R.string.rotate_artwork),
                        description = "",
                        checked = options.rotateArtwork,
                        onCheckedChange = { checked -> AlbumFramePreferences.update(prefs) { it.copy(rotateArtwork = checked) } },
                        index = 5,
                        count = 6,
                        icon = Symbols.Album,
                    )
                }
            }
        }
    }
}
