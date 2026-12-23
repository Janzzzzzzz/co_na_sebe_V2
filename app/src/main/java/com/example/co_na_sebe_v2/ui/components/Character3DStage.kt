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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import java.util.concurrent.atomic.AtomicLong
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
private const val RESUME_HEARTBEAT_TIMEOUT_MS = 450L
private const val LOADING_SPINNER_DELAY_MS = 240L

// Locked camera lens (28mm on 24mm vertical sensor) and CharacterRoot scale so character size
// and vertical placement stay 100% identical across Auto, MINIMAL, and DETAILED display modes.
internal const val LOCKED_CAMERA_FOCAL_LENGTH_MM = 28.0
internal const val LOCKED_CHARACTER_ROOT_SCALE = 1.0f
private const val CAMERA_FRAMING_LERP = 0.16f

/**
 * Vertical framing slot for the 3D character in portrait mode.
 * Camera distance (`z`), focal length (28mm), and `CharacterRoot` scale (`1.0f`) remain locked
 * across all slots so the character never shrinks—only `camY`/`lookAtY` shifts vertically to
 * remove empty space below the shoes in Minimal and Auto modes.
 */
enum class CharacterVerticalPlacement {
    /** Detailed mode with bottom weather readout and two-thumb range slider. */
    STANDARD_DETAILED,

    /** Minimal mode (with raised single-thumb slider) or Auto + Detailed (readout only). */
    LOWERED_COMPACT,

    /** Auto + Minimal mode (no readout and no slider) — grounded comfortably lower on screen. */
    LOWERED_AUTO_MINIMAL,
}

internal data class LockedCameraFraming(
    val z: Float,
    val lookAtY: Float,
    val camY: Float,
    val focalLengthMm: Double = LOCKED_CAMERA_FOCAL_LENGTH_MM,
    val characterRootScale: Float = LOCKED_CHARACTER_ROOT_SCALE,
)

/**
 * Returns deterministic camera framing with locked distance (`z`), lens focal length (`28mm`),
 * and `CharacterRoot` scale (`1.0f`).
 *
 * - In Portrait, `z` stays identical across Auto, MINIMAL, and DETAILED so the character keeps
 *   the exact same large scale; `camY`/`lookAtY` lowers the character cleanly in `LOWERED_COMPACT`
 *   and `LOWERED_AUTO_MINIMAL` to remove excess empty space below the shoes without clipping the
 *   head, winter beanie, shoes, or open umbrella.
 * - In Landscape, the 3D viewport always spans full safe height with fixed vertical framing.
 */
internal fun computeLockedCameraFraming(
    isLandscape: Boolean,
    hasUmbrella: Boolean,
    verticalPlacement: CharacterVerticalPlacement = CharacterVerticalPlacement.STANDARD_DETAILED,
): LockedCameraFraming = when {
    isLandscape && hasUmbrella -> LockedCameraFraming(
        z = 3.15f,
        lookAtY = 1.06f,
        camY = 1.08f,
    )

    isLandscape -> LockedCameraFraming(
        z = 2.75f,
        lookAtY = 0.96f,
        camY = 0.98f,
    )

    hasUmbrella -> {
        val y = when (verticalPlacement) {
            CharacterVerticalPlacement.STANDARD_DETAILED -> 0.68f
            CharacterVerticalPlacement.LOWERED_COMPACT -> 0.94f
            CharacterVerticalPlacement.LOWERED_AUTO_MINIMAL -> 1.04f
        }
        LockedCameraFraming(
            z = 4.12f,
            lookAtY = y,
            camY = y,
        )
    }

    else -> {
        val y = when (verticalPlacement) {
            CharacterVerticalPlacement.STANDARD_DETAILED -> 0.60f
            CharacterVerticalPlacement.LOWERED_COMPACT -> 0.88f
            CharacterVerticalPlacement.LOWERED_AUTO_MINIMAL -> 0.98f
        }
        LockedCameraFraming(
            z = 3.68f,
            lookAtY = y,
            camY = y,
        )
    }
}

private class CameraFramingState(initial: LockedCameraFraming) {
    var currentZ: Float = initial.z
    var currentLookAtY: Float = initial.lookAtY
    var currentCamY: Float = initial.camY
}

private data class ProjectedShadowAnchor(
    val centerX: Float,
    val centerY: Float,
    val radiusX: Float,
)

/**
 * Lock-free rotation holder read directly in Filament's `onFrame` loop.
 * Touch dragging mutates [dragYaw]/[dragTilt] synchronously without spawning per-frame coroutines
 * or fighting `Animatable`'s `MutatorMutex`, eliminating drag stalls across recompositions.
 */
private class CharacterRotationState {
    @Volatile
    var isDragging: Boolean = false

    @Volatile
    var dragYaw: Float = 0f

    @Volatile
    var dragTilt: Float = 0f

    @Volatile
    var spinYaw: Float = 0f
}

@Composable
fun Character3DStage(
    targetAppearance: CharacterAppearance,
    modifier: Modifier = Modifier,
    isLandscape: Boolean = false,
    verticalPlacement: CharacterVerticalPlacement = CharacterVerticalPlacement.STANDARD_DETAILED,
) {
    val isInPreview = LocalInspectionMode.current
    if (isInPreview) {
        PreviewFallbackStage(
            appearance = targetAppearance,
            verticalPlacement = verticalPlacement,
            modifier = modifier,
        )
        return
    }

    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    // Currently rendered outfit/umbrella on the 3D mesh (swapped at 180° during spin-swap).
    var displayedAppearance by remember { mutableStateOf(targetAppearance) }
    var debouncedTarget by remember { mutableStateOf(targetAppearance) }

    // Lock-free rotation state + spring-back / spin-swap Animatables.
    val rotationState = remember { CharacterRotationState() }
    val springYaw = remember { Animatable(0f) }
    val springTilt = remember { Animatable(0f) }
    val spinYaw = remember { Animatable(0f) }

    // Snapshot float read strictly inside GroundContactShadow's Canvas draw phase (no recomposition).
    var shadowTiltDegrees by remember { mutableFloatStateOf(0f) }

    // Non-state refs so touch down/up and per-frame updates never force recomposition.
    val springBackJobRef = remember { AtomicReference<Job?>(null) }
    val currentCoroutineScope by rememberUpdatedState(coroutineScope)

    // Projected screen-space anchor of the character's shoe soles (world origin y = 0, z = 0).
    var shadowAnchor by remember { mutableStateOf<ProjectedShadowAnchor?>(null) }

    // Lifecycle-driven Filament surface recovery:
    // - On ON_STOP (app moved to background / screen off), unmount the Filament TextureView
    //   session cleanly before Android invalidates its GPU SurfaceTexture.
    // - On ON_START / ON_RESUME, bump sceneSessionKey to attach a fresh SwapChain & TextureView
    //   and re-apply outfit/umbrella visibility so the character never disappears after resume.
    // - Across ON_PAUSE -> ON_RESUME (e.g. system dialogs without ON_STOP), re-assert mesh
    //   visibility and verify via frame heartbeat that rendering is live, recovering if stalled.
    var isForegroundActive by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    var sceneSessionKey by remember { mutableIntStateOf(0) }
    var resumeCheckToken by remember { mutableIntStateOf(0) }
    var visibilityRefreshToken by remember { mutableIntStateOf(0) }
    val renderedFrameCountRef = remember { AtomicLong(0L) }

    DisposableEffect(lifecycleOwner) {
        var wasStopped = false
        var wasPaused = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    wasPaused = true
                }

                Lifecycle.Event.ON_STOP -> {
                    wasStopped = true
                    isForegroundActive = false
                }

                Lifecycle.Event.ON_START -> {
                    if (wasStopped) {
                        wasStopped = false
                        sceneSessionKey += 1
                    }
                    isForegroundActive = true
                }

                Lifecycle.Event.ON_RESUME -> {
                    isForegroundActive = true
                    if (wasPaused) {
                        wasPaused = false
                        visibilityRefreshToken += 1
                        resumeCheckToken += 1
                    }
                }

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Resume heartbeat watchdog: if Android silently detached the TextureView surface across
    // ON_PAUSE -> ON_RESUME without firing ON_STOP, recover automatically within 450 ms.
    LaunchedEffect(resumeCheckToken) {
        if (resumeCheckToken == 0) return@LaunchedEffect
        val frameCountAtResume = renderedFrameCountRef.get()
        delay(RESUME_HEARTBEAT_TIMEOUT_MS)
        if (isForegroundActive && renderedFrameCountRef.get() == frameCountAtResume) {
            sceneSessionKey += 1
        }
    }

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
            val startAngle = rotationState.spinYaw % 360f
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
                rotationState.spinYaw = value
                if (!swapped && value >= 180f) {
                    swapped = true
                    displayedAppearance = nextAppearance
                }
            }
        } finally {
            if (!swapped) {
                displayedAppearance = nextAppearance
            }
            rotationState.spinYaw = 0f
            spinYaw.snapTo(0f)
        }
    }

    // Grounded dark contact shadow adapted for both solid light and solid dark surfaces.
    val isDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val shadowColor = if (isDarkSurface) {
        Color.Black.copy(alpha = 0.58f)
    } else {
        Color.Black.copy(alpha = 0.22f)
    }
    val shadowAmbient = if (isDarkSurface) {
        Color.Black.copy(alpha = 0.22f)
    } else {
        Color.Black.copy(alpha = 0.07f)
    }

    // Fixed, layout-stable stage root. The Filament viewport is keyed on sceneSessionKey so it
    // cleanly re-attaches after backgrounding, while the isolated gesture overlay sits directly
    // above it and is NEVER torn down or blocked across Auto, MINIMAL, or DETAILED modes.
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        // Soft ground contact shadow projected directly onto the shoe-sole ground plane (y = 0, z = 0).
        val fallbackShadowYFraction = if (isLandscape) {
            0.84f
        } else {
            when (verticalPlacement) {
                CharacterVerticalPlacement.STANDARD_DETAILED -> 0.68f
                CharacterVerticalPlacement.LOWERED_COMPACT -> 0.78f
                CharacterVerticalPlacement.LOWERED_AUTO_MINIMAL -> 0.81f
            }
        }
        GroundContactShadow(
            anchorProvider = { shadowAnchor },
            tiltDegreesProvider = { shadowTiltDegrees },
            fallbackYFraction = fallbackShadowYFraction,
            coreColor = shadowColor,
            haloColor = shadowAmbient,
            modifier = Modifier.fillMaxSize(),
        )

        if (isForegroundActive) {
            key(sceneSessionKey) {
                FilamentCharacterViewport(
                    displayedAppearance = displayedAppearance,
                    isLandscape = isLandscape,
                    verticalPlacement = verticalPlacement,
                    rotationState = rotationState,
                    visibilityRefreshToken = visibilityRefreshToken,
                    renderedFrameCountRef = renderedFrameCountRef,
                    onShadowAnchorChanged = { nextAnchor ->
                        val prev = shadowAnchor
                        if (prev == null ||
                            abs(prev.centerX - nextAnchor.centerX) > 1.5f ||
                            abs(prev.centerY - nextAnchor.centerY) > 1.5f ||
                            abs(prev.radiusX - nextAnchor.radiusX) > 1.5f
                        ) {
                            shadowAnchor = nextAnchor
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // Dedicated isolated gesture overlay drawn strictly ON TOP of SceneView.
        // Uses PointerEventPass.Initial so events landing on the stage are claimed before
        // AndroidView's PointerInteropFilter can dispatch or swallow them on TextureView,
        // while sibling UI controls (TopLocationBar, HourlyScrubberBar) rendered above
        // Character3DStage still receive their own touches first.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(1f)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Initial,
                        )
                        down.consume()

                        // Cancel any in-progress spring-back immediately when touched again.
                        rotationState.isDragging = true
                        springBackJobRef.getAndSet(null)?.cancel()

                        val activePointerId = down.id

                        try {
                            while (true) {
                                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                val anyPressed = event.changes.any { it.pressed }
                                if (!anyPressed) {
                                    event.changes.forEach { it.consume() }
                                    break
                                }

                                // Only rotate on single-finger drag; consume multi-touch so extra
                                // pointers never leak or stall the gesture loop.
                                val pressedCount = event.changes.count { it.pressed }
                                val change = event.changes.firstOrNull {
                                    it.id == activePointerId && it.pressed
                                }
                                if (pressedCount == 1 && change != null) {
                                    val delta = change.positionChangeIgnoreConsumed()
                                    if (delta != Offset.Zero) {
                                        rotationState.dragYaw = (rotationState.dragYaw + delta.x * YAW_DEG_PER_PX)
                                            .coerceIn(MIN_YAW_DEG, MAX_YAW_DEG)
                                        rotationState.dragTilt = (rotationState.dragTilt + delta.y * TILT_DEG_PER_PX)
                                            .coerceIn(MIN_TILT_DEG, MAX_TILT_DEG)
                                        shadowTiltDegrees = rotationState.dragTilt
                                    }
                                }
                                event.changes.forEach { it.consume() }
                            }
                        } finally {
                            rotationState.isDragging = false
                            val releaseYaw = rotationState.dragYaw
                            val releaseTilt = rotationState.dragTilt

                            // Always smoothly spring back to front-facing pose (0°, 0°) on lift or cancel.
                            val job = currentCoroutineScope.launch {
                                launch {
                                    springYaw.snapTo(releaseYaw)
                                    springYaw.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(
                                            dampingRatio = 0.62f,
                                            stiffness = Spring.StiffnessLow * 1.35f,
                                        ),
                                    ) {
                                        if (!rotationState.isDragging) {
                                            rotationState.dragYaw = value
                                        }
                                    }
                                }
                                launch {
                                    springTilt.snapTo(releaseTilt)
                                    springTilt.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(
                                            dampingRatio = 0.68f,
                                            stiffness = Spring.StiffnessLow * 1.45f,
                                        ),
                                    ) {
                                        if (!rotationState.isDragging) {
                                            rotationState.dragTilt = value
                                            shadowTiltDegrees = value
                                        }
                                    }
                                }
                            }
                            springBackJobRef.getAndSet(job)?.cancel()
                        }
                    }
                },
        )
    }
}

@Composable
private fun FilamentCharacterViewport(
    displayedAppearance: CharacterAppearance,
    isLandscape: Boolean,
    verticalPlacement: CharacterVerticalPlacement,
    rotationState: CharacterRotationState,
    visibilityRefreshToken: Int,
    renderedFrameCountRef: AtomicLong,
    onShadowAnchorChanged: (ProjectedShadowAnchor) -> Unit,
    modifier: Modifier = Modifier,
) {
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

    val initialFraming = remember(isLandscape) {
        computeLockedCameraFraming(
            isLandscape = isLandscape,
            hasUmbrella = displayedAppearance.hasUmbrella,
            verticalPlacement = verticalPlacement,
        )
    }
    val cameraFramingState = remember(isLandscape) { CameraFramingState(initialFraming) }
    val currentHasUmbrella by rememberUpdatedState(displayedAppearance.hasUmbrella)
    val currentIsLandscape by rememberUpdatedState(isLandscape)
    val currentVerticalPlacement by rememberUpdatedState(verticalPlacement)
    val latestOnShadowAnchorChanged by rememberUpdatedState(onShadowAnchorChanged)

    // Locked 28mm lens + consistent position/lookAt so scale & vertical framing remain identical
    // across Auto, MINIMAL, and DETAILED display modes.
    val cameraNode = rememberCameraNode(engine) {
        focalLength = initialFraming.focalLengthMm
        position = Position(x = 0f, y = initialFraming.camY, z = initialFraming.z)
        lookAt(Position(x = 0f, y = initialFraming.lookAtY, z = 0f))
    }

    val modelInstance = rememberModelInstance(modelLoader, CHARACTER_ASSET_PATH)
    val pivotNodeRef = remember { AtomicReference<NodeImpl?>(null) }
    var modelNodeRef by remember { mutableStateOf<ModelNodeImpl?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            pivotNodeRef.set(null)
            modelNodeRef = null
        }
    }

    // Apply mesh visibility whenever the displayed appearance, model instance, or resume token updates.
    LaunchedEffect(modelNodeRef, displayedAppearance, visibilityRefreshToken) {
        modelNodeRef?.let { node ->
            applyAppearanceVisibility(node, displayedAppearance)
        }
    }

    // Delay loading spinner slightly so fast background resumes never flicker a spinner.
    var showLoadingSpinner by remember { mutableStateOf(false) }
    LaunchedEffect(modelInstance) {
        if (modelInstance != null) {
            showLoadingSpinner = false
        } else {
            delay(LOADING_SPINNER_DELAY_MS)
            showLoadingSpinner = true
        }
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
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
            onTouchEvent = { _, _ -> false },
            onFrame = {
                renderedFrameCountRef.incrementAndGet()

                // Drive pivot rotation directly in the Filament render loop so dragging and
                // spin-swapping stay 100% smooth and independent of Compose recomposition.
                pivotNodeRef.get()?.rotation = Rotation(
                    x = rotationState.dragTilt,
                    y = rotationState.dragYaw + rotationState.spinYaw,
                    z = 0f,
                )

                val viewport = filamentView.viewport
                if (viewport.width > 0 && viewport.height > 0) {
                    val targetFraming = computeLockedCameraFraming(
                        isLandscape = currentIsLandscape,
                        hasUmbrella = currentHasUmbrella,
                        verticalPlacement = currentVerticalPlacement,
                    )
                    val dz = targetFraming.z - cameraFramingState.currentZ
                    val dy = targetFraming.lookAtY - cameraFramingState.currentLookAtY
                    val dcy = targetFraming.camY - cameraFramingState.currentCamY
                    if (abs(dz) > 0.002f || abs(dy) > 0.002f || abs(dcy) > 0.002f) {
                        cameraFramingState.currentZ += dz * CAMERA_FRAMING_LERP
                        cameraFramingState.currentLookAtY += dy * CAMERA_FRAMING_LERP
                        cameraFramingState.currentCamY += dcy * CAMERA_FRAMING_LERP
                        cameraNode.position = Position(
                            x = 0f,
                            y = cameraFramingState.currentCamY,
                            z = cameraFramingState.currentZ,
                        )
                        cameraNode.lookAt(
                            targetWorldPosition = Position(
                                x = 0f,
                                y = cameraFramingState.currentLookAtY,
                                z = 0f,
                            ),
                            smooth = false,
                        )
                    }

                    // Project world origin (0, 0, 0) — the exact soles of the character's shoes
                    // on the Z = 0 ground plane — into viewport pixel coordinates for shadow alignment.
                    val feetCenter = filamentView.worldToScreen(Position(0f, 0.0f, 0f))
                    val feetEdge = filamentView.worldToScreen(Position(0.44f, 0.0f, 0f))
                    if (feetCenter != null && feetEdge != null) {
                        latestOnShadowAnchorChanged(
                            ProjectedShadowAnchor(
                                centerX = feetCenter.x,
                                centerY = feetCenter.y,
                                radiusX = abs(feetEdge.x - feetCenter.x).coerceAtLeast(48f),
                            ),
                        )
                    }
                }
            },
        ) {
            modelInstance?.let { instance ->
                // Pivot at waist center (y = 0.95m) so spin & tilt never wobble horizontally
                // even when the off-center Prop_Umbrella mesh is active.
                Node(
                    position = Position(x = 0f, y = 0.95f, z = 0f),
                    scale = Scale(LOCKED_CHARACTER_ROOT_SCALE),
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
                        scale = Scale(LOCKED_CHARACTER_ROOT_SCALE),
                        apply = {
                            modelNodeRef = this
                            applyAppearanceVisibility(this, displayedAppearance)
                        },
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = showLoadingSpinner && modelInstance == null,
            enter = fadeIn(),
            exit = fadeOut(animationSpec = tween(200)),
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
    fallbackYFraction: Float,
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
            Offset(x = size.width * 0.5f, y = size.height * fallbackYFraction)
        }
        val radiusX = anchor?.radiusX ?: (size.width * 0.26f)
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
    verticalPlacement: CharacterVerticalPlacement = CharacterVerticalPlacement.STANDARD_DETAILED,
) {
    val isDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val shadowColor = if (isDarkSurface) {
        Color.Black.copy(alpha = 0.58f)
    } else {
        Color.Black.copy(alpha = 0.22f)
    }
    val shadowAmbient = if (isDarkSurface) {
        Color.Black.copy(alpha = 0.22f)
    } else {
        Color.Black.copy(alpha = 0.07f)
    }
    val fallbackY = when (verticalPlacement) {
        CharacterVerticalPlacement.STANDARD_DETAILED -> 0.68f
        CharacterVerticalPlacement.LOWERED_COMPACT -> 0.78f
        CharacterVerticalPlacement.LOWERED_AUTO_MINIMAL -> 0.81f
    }
    val topPad = when (verticalPlacement) {
        CharacterVerticalPlacement.STANDARD_DETAILED -> 60.dp
        CharacterVerticalPlacement.LOWERED_COMPACT -> 108.dp
        CharacterVerticalPlacement.LOWERED_AUTO_MINIMAL -> 128.dp
    }
    val bottomPad = when (verticalPlacement) {
        CharacterVerticalPlacement.STANDARD_DETAILED -> 204.dp
        CharacterVerticalPlacement.LOWERED_COMPACT -> 160.dp
        CharacterVerticalPlacement.LOWERED_AUTO_MINIMAL -> 124.dp
    }
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        GroundContactShadow(
            anchorProvider = { null },
            tiltDegreesProvider = { 0f },
            fallbackYFraction = fallbackY,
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
                .padding(start = 16.dp, end = 16.dp, top = topPad, bottom = bottomPad),
        )
    }
}
