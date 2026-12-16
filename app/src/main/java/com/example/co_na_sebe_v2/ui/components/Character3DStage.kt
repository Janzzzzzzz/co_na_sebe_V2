package com.example.co_na_sebe_v2.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.co_na_sebe_v2.domain.evaluator.OutfitMapper
import com.example.co_na_sebe_v2.domain.model.CharacterAppearance
import io.github.sceneview.SceneView
import io.github.sceneview.SurfaceType
import io.github.sceneview.math.Position
import io.github.sceneview.math.Rotation
import io.github.sceneview.math.Scale
import io.github.sceneview.node.ModelNode as ModelNodeImpl
import io.github.sceneview.node.Node as NodeImpl
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberEnvironment
import io.github.sceneview.rememberEnvironmentLoader
import io.github.sceneview.rememberFillLightNode
import io.github.sceneview.rememberMainLightNode
import io.github.sceneview.rememberModelInstance
import io.github.sceneview.rememberModelLoader
import io.github.sceneview.rememberView
import io.github.sceneview.utils.worldToScreen
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

private const val CHARACTER_ASSET_PATH = "char_jan_weather.glb"
private const val MIN_YAW_DEG = -180f
private const val MAX_YAW_DEG = 180f
private const val MIN_TILT_DEG = -15f
private const val MAX_TILT_DEG = 20f
private const val YAW_DEG_PER_PX = 0.42f
private const val TILT_DEG_PER_PX = 0.14f
private const val OUTFIT_DEBOUNCE_MS = 130L
private const val SPIN_SWAP_DURATION_MS = 380

private data class ProjectedShadowAnchor(
    val centerX: Float,
    val centerY: Float,
    val radiusX: Float,
)

@Composable
fun Character3DStage(
    targetAppearance: CharacterAppearance,
    modifier: Modifier = Modifier,
    isLandscape: Boolean = false,
) {
    val isInPreview = LocalInspectionMode.current
    if (isInPreview) {
        PreviewFallbackStage(
            appearance = targetAppearance,
            modifier = modifier,
        )
        return
    }

    val view = LocalView.current
    val coroutineScope = rememberCoroutineScope()

    // Currently rendered outfit/umbrella on the 3D mesh (swapped at 180° during spin-swap).
    var displayedAppearance by remember { mutableStateOf(targetAppearance) }
    var debouncedTarget by remember { mutableStateOf(targetAppearance) }

    // Interactive user drag angles with damped spring-back to (0°, 0°).
    val userYaw = remember { Animatable(0f) }
    val userTilt = remember { Animatable(0f) }
    val spinYaw = remember { Animatable(0f) }

    // Non-state refs so touch down/up and per-frame updates never force recomposition.
    val springBackJobRef = remember { AtomicReference<Job?>(null) }
    val pivotNodeRef = remember { AtomicReference<NodeImpl?>(null) }
    val currentCoroutineScope by rememberUpdatedState(coroutineScope)

    // Reference to the Filament ModelNode to toggle outfit & umbrella submeshes.
    var modelNodeRef by remember { mutableStateOf<ModelNodeImpl?>(null) }

    // Projected screen-space anchor of the character's shoe soles (world origin y = 0, z = 0).
    var shadowAnchor by remember { mutableStateOf<ProjectedShadowAnchor?>(null) }

    // Debounce rapid slider scrubbing (~130 ms) to prevent overlapping 360° spins.
    LaunchedEffect(targetAppearance) {
        if (targetAppearance == debouncedTarget) return@LaunchedEffect
        delay(OUTFIT_DEBOUNCE_MS)
        debouncedTarget = targetAppearance
    }

    // 360° Spin-Swap animation whenever the debounced target outfit or umbrella changes.
    LaunchedEffect(debouncedTarget) {
        if (debouncedTarget == displayedAppearance) return@LaunchedEffect
        val nextAppearance = debouncedTarget
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)

        var swapped = false
        try {
            val startAngle = spinYaw.value % 360f
            spinYaw.snapTo(startAngle)
            val remainingFraction = ((360f - startAngle) / 360f).coerceIn(0.25f, 1f)
            val duration = (SPIN_SWAP_DURATION_MS * remainingFraction).toInt().coerceAtLeast(180)

            spinYaw.animateTo(
                targetValue = 360f,
                animationSpec = tween(
                    durationMillis = duration,
                    easing = FastOutSlowInEasing,
                ),
            ) {
                if (!swapped && value >= 180f) {
                    swapped = true
                    displayedAppearance = nextAppearance
                }
            }
        } finally {
            if (!swapped) {
                displayedAppearance = nextAppearance
            }
            spinYaw.snapTo(0f)
        }
    }

    // Apply mesh visibility whenever the displayed appearance or model instance updates.
    LaunchedEffect(modelNodeRef, displayedAppearance) {
        modelNodeRef?.let { node ->
            applyAppearanceVisibility(node, displayedAppearance)
        }
    }

    val engine = rememberEngine()
    val filamentView = rememberView(engine)
    val modelLoader = rememberModelLoader(engine)
    val environmentLoader = rememberEnvironmentLoader(engine)
    val environment = rememberEnvironment(environmentLoader, isOpaque = false)

    // Balanced studio lighting: warm key light + soft opposite fill for crisp fabric readability.
    val mainLightNode = rememberMainLightNode(engine) {
        intensity = 95_000f
        position = Position(x = 2.2f, y = 3.8f, z = 3.4f)
        lookAt(Position(x = 0f, y = 1.0f, z = 0f))
    }
    val fillLightNode = rememberFillLightNode(engine) {
        intensity = 38_000f
        position = Position(x = -2.4f, y = 2.2f, z = 2.2f)
        lookAt(Position(x = 0f, y = 1.0f, z = 0f))
    }

    // Locked camera framing: centered on character torso with comfortable headroom for umbrella.
    // Slightly closer in landscape so the full-height right-hand stage feels large and prominent.
    val cameraNode = rememberCameraNode(engine) {
        position = if (isLandscape) {
            Position(x = 0f, y = 1.06f, z = 3.45f)
        } else {
            Position(x = 0f, y = 1.06f, z = 3.85f)
        }
        lookAt(
            if (isLandscape) Position(x = 0f, y = 1.02f, z = 0f)
            else Position(x = 0f, y = 0.98f, z = 0f),
        )
    }

    val modelInstance = rememberModelInstance(modelLoader, CHARACTER_ASSET_PATH)

    val shadowColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f)
    val shadowAmbient = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        // Soft ground contact shadow projected directly onto the shoe-sole ground plane (y = 0, z = 0).
        GroundContactShadow(
            anchorProvider = { shadowAnchor },
            tiltDegreesProvider = { userTilt.value },
            coreColor = shadowColor,
            haloColor = shadowAmbient,
            modifier = Modifier.fillMaxSize(),
        )

        // Transparent TextureSurface SceneView composited cleanly inside Material You UI.
        // onGestureListener = null and cameraManipulator = null ensure the underlying TextureView
        // never competes with our Compose pointerInput(Unit) touch rotation overlay.
        SceneView(
            modifier = Modifier.fillMaxSize(),
            surfaceType = SurfaceType.TextureSurface,
            engine = engine,
            view = filamentView,
            modelLoader = modelLoader,
            environmentLoader = environmentLoader,
            isOpaque = false,
            autoCenterContent = false,
            autoFitContent = false,
            environment = environment,
            mainLightNode = mainLightNode,
            fillLightNode = fillLightNode,
            cameraNode = cameraNode,
            cameraManipulator = null,
            onGestureListener = null,
            onFrame = {
                // Drive pivot rotation directly in the Filament render loop so dragging and
                // spin-swapping stay 100% smooth and independent of Compose recomposition.
                pivotNodeRef.get()?.rotation = Rotation(
                    x = userTilt.value,
                    y = userYaw.value + spinYaw.value,
                    z = 0f,
                )

                // Project world origin (0, 0, 0) — the exact soles of the character's shoes on
                // the Z = 0 ground plane — into viewport pixel coordinates for shadow alignment.
                val viewport = filamentView.viewport
                if (viewport.width > 0 && viewport.height > 0) {
                    val feetCenter = filamentView.worldToScreen(Position(0f, 0.0f, 0f))
                    val feetEdge = filamentView.worldToScreen(Position(0.44f, 0.0f, 0f))
                    if (feetCenter != null && feetEdge != null) {
                        val nextAnchor = ProjectedShadowAnchor(
                            centerX = feetCenter.x,
                            centerY = feetCenter.y,
                            radiusX = abs(feetEdge.x - feetCenter.x).coerceAtLeast(48f),
                        )
                        val prev = shadowAnchor
                        if (prev == null ||
                            abs(prev.centerX - nextAnchor.centerX) > 1.5f ||
                            abs(prev.centerY - nextAnchor.centerY) > 1.5f ||
                            abs(prev.radiusX - nextAnchor.radiusX) > 1.5f
                        ) {
                            shadowAnchor = nextAnchor
                        }
                    }
                }
            },
        ) {
            modelInstance?.let { instance ->
                // Pivot at waist center (y = 0.95m) so spin & tilt never wobble horizontally
                // even when the off-center Prop_Umbrella mesh is active.
                // Rotation is driven imperatively in onFrame above so recomposition never
                // clobbers or stalls touch interaction.
                Node(
                    position = Position(x = 0f, y = 0.95f, z = 0f),
                    apply = {
                        pivotNodeRef.set(this)
                    },
                ) {
                    ModelNode(
                        modelInstance = instance,
                        autoAnimate = false,
                        scaleToUnits = null,
                        centerOrigin = null,
                        position = Position(x = 0f, y = -0.95f, z = 0f),
                        scale = Scale(1.0f),
                        apply = {
                            modelNodeRef = this
                            applyAppearanceVisibility(this, displayedAppearance)
                        },
                    )
                }
            }
        }

        // Dedicated single-finger touch overlay restricted to the 3D stage viewport.
        // Keyed on Unit so changing hours, outfits, or labels NEVER cancels or resets gestures.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        // Cancel any in-progress spring-back immediately when touched again.
                        springBackJobRef.getAndSet(null)?.cancel()

                        val activePointerId = down.id
                        var dragYaw = userYaw.value
                        var dragTilt = userTilt.value

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == activePointerId }
                                if (change == null || !change.pressed) {
                                    break
                                }
                                // Only rotate on single-finger drag; ignore pinch/two-finger pan.
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount == 1) {
                                    val delta = change.positionChange()
                                    if (delta != Offset.Zero) {
                                        dragYaw = (dragYaw + delta.x * YAW_DEG_PER_PX)
                                            .coerceIn(MIN_YAW_DEG, MAX_YAW_DEG)
                                        dragTilt = (dragTilt + delta.y * TILT_DEG_PER_PX)
                                            .coerceIn(MIN_TILT_DEG, MAX_TILT_DEG)
                                        val targetYaw = dragYaw
                                        val targetTilt = dragTilt
                                        currentCoroutineScope.launch {
                                            userYaw.snapTo(targetYaw)
                                            userTilt.snapTo(targetTilt)
                                        }
                                        change.consume()
                                    }
                                } else {
                                    // Consume extra pointers to prevent unwanted zoom/pan leakage.
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        } finally {
                            // Always smoothly spring back to front-facing pose (0°, 0°) on lift or cancel.
                            val job = currentCoroutineScope.launch {
                                launch {
                                    userYaw.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(
                                            dampingRatio = 0.62f,
                                            stiffness = Spring.StiffnessLow * 1.35f,
                                        ),
                                    )
                                }
                                launch {
                                    userTilt.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(
                                            dampingRatio = 0.68f,
                                            stiffness = Spring.StiffnessLow * 1.45f,
                                        ),
                                    )
                                }
                            }
                            springBackJobRef.getAndSet(job)?.cancel()
                        }
                    }
                },
        )

        // Subtle loading state while GLB streams from assets into Filament.
        AnimatedVisibility(
            visible = modelInstance == null,
            enter = fadeIn(),
            exit = fadeOut(animationSpec = tween(250)),
            modifier = Modifier.align(Alignment.Center),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(32.dp),
                strokeWidth = 2.5.dp,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
            )
        }
    }
}

private fun applyAppearanceVisibility(
    modelNode: ModelNodeImpl,
    appearance: CharacterAppearance,
) {
    val targetOutfitNode = appearance.outfit.glbNodeName
    modelNode.renderableNodes.forEach { child ->
        val nodeName = child.name ?: return@forEach
        child.isVisible = when {
            nodeName == OutfitMapper.BASE_CHARACTER_NODE -> true
            nodeName == OutfitMapper.UMBRELLA_NODE -> appearance.hasUmbrella
            nodeName in OutfitMapper.ALL_OUTFIT_NODES -> nodeName == targetOutfitNode
            else -> true
        }
    }
}

@Composable
private fun GroundContactShadow(
    anchorProvider: () -> ProjectedShadowAnchor?,
    tiltDegreesProvider: () -> Float,
    coreColor: Color,
    haloColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val anchor = anchorProvider()
        val shadowCenter = if (anchor != null) {
            Offset(x = anchor.centerX, y = anchor.centerY)
        } else {
            // Fallback before first projected Filament frame
            Offset(x = size.width * 0.5f, y = size.height * 0.73f)
        }
        val radiusX = anchor?.radiusX ?: (size.width * 0.24f)
        val tiltDegrees = tiltDegreesProvider()
        val tiltFactor = (1f + (tiltDegrees / 90f)).coerceIn(0.82f, 1.22f)

        scale(scaleX = 1f, scaleY = 0.28f * tiltFactor, pivot = shadowCenter) {
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to coreColor,
                        0.45f to haloColor,
                        1.0f to Color.Transparent,
                    ),
                    center = shadowCenter,
                    radius = radiusX,
                ),
                radius = radiusX,
                center = shadowCenter,
            )
        }
    }
}

@Composable
private fun PreviewFallbackStage(
    appearance: CharacterAppearance,
    modifier: Modifier = Modifier,
) {
    val shadowColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)
    val shadowAmbient = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        GroundContactShadow(
            anchorProvider = { null },
            tiltDegreesProvider = { 0f },
            coreColor = shadowColor,
            haloColor = shadowAmbient,
            modifier = Modifier.fillMaxSize(),
        )
        Image(
            painter = painterResource(id = OutfitMapper.widgetDrawableRes(appearance)),
            contentDescription = appearance.outfit.displayLabel,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 12.dp),
        )
    }
}
