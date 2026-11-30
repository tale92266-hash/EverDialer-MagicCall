/*
 * Ever Dialer - Magic Call (Outgoing) / SmartDialer Pro.
 *
 * Copyright (C) 2026 Hari Prabhu and Ever Dialer contributors
 * (https://github.com/hari161008/Ever-Dialer)
 *
 * v14.2.5 — Liquid Glass TEST version (Sam's order, spec approved
 * 2026-11-30). Shared helpers so the five test surfaces all use the
 * SAME glass recipe as the app's own BottomBar pill (the proven
 * pattern): colorControls(brightness/saturation from the element's
 * LiquidGlassElementConfig) + blur + lens, Highlight.Default, no
 * shadow, and a theme-aware frost surface on top so text stays
 * readable and no surface is ever transparent-empty.
 *
 * NOTE on the spec's "add io.github.kyant0:backdrop:2.0.1" step: it
 * was NOT done — upstream Ever Dialer already vendors Kyant's
 * Backdrop engine in-app under
 * com.coolappstore.everdialer.by.svhp.liquidglass (same files/API:
 * Backdrop, drawBackdrop, effects/Blur+Lens+ColorFilter, backdrops/
 * LayerBackdrop, highlight/Highlight), already wired to the global
 * LocalLiquidGlassBackdrop, the master KEY_LIQUID_GLASS switch and
 * the per-element configs. Adding the Maven artifact would ship a
 * second copy of the same engine and a second dependency for zero
 * benefit. All glass in this version uses the vendored engine.
 */

package com.coolappstore.everdialer.by.svhp.view.components

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.coolappstore.everdialer.by.svhp.controller.util.LiquidGlassElementConfig
import com.coolappstore.everdialer.by.svhp.controller.util.PreferenceManager
import com.coolappstore.everdialer.by.svhp.liquidglass.Backdrop
import com.coolappstore.everdialer.by.svhp.liquidglass.BackdropEffectScope
import com.coolappstore.everdialer.by.svhp.liquidglass.LocalLiquidGlassBackdrop
import com.coolappstore.everdialer.by.svhp.liquidglass.drawBackdrop
import com.coolappstore.everdialer.by.svhp.liquidglass.effects.blur
import com.coolappstore.everdialer.by.svhp.liquidglass.effects.colorControls
import com.coolappstore.everdialer.by.svhp.liquidglass.effects.lens
import com.coolappstore.everdialer.by.svhp.liquidglass.highlight.Highlight
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * v14.2.11 — per-effect isolation test flags (Sam's order, 2026-11-30).
 * Marker #3 proved glass ON = native crash a third time (launch
 * started glass OFF, first frame fine, Sam turned glass ON in
 * Settings, crash within 17s; guard fired on the FIRST relaunch —
 * v14.2.10's guard fix works). Which shader kills the RenderThread
 * is still unknown, so the three suspect effects are now separately
 * switchable from Settings > Liquid & Blur Effects (all default
 * OFF): Blur = platform RenderEffect.createBlurEffect (no
 * RuntimeShader); Highlight = Highlight shader; Lens = lens
 * refraction RuntimeShader. colorControls is NOT gated — it is a
 * ColorMatrixColorFilter (no shader), the safe baseline every test
 * step shares. With master ON + all three OFF only the colour
 * matrix runs: if it still crashes, the culprit is the backdrop
 * layer itself, not any effect.
 */
data class LgTestEffects(
    val blur: Boolean = false,
    val highlight: Boolean = false,
    val lens: Boolean = false
)

/**
 * v14.2.13 — Marker #8 (Sam, 2026-11-30 17:00 IST) proved the backdrop
 * LAYER itself crashes the RenderThread: master ON + all three test
 * effects OFF still crashed natively after the first frame (first-frame
 * drawn 17:00:07, guard fired 17:00:22, no Java log). The layer
 * records the whole content into the glass engine's offscreen layer
 * on EVERY draw (`recordLayer` in LayerBackdropNode) — even when zero
 * effects are running, so the recording buys nothing and only risks
 * the Adreno SIGSEGV this device family is prone to (MainActivity
 * documents it). Precedent: v14.2.8's first launch crashed with
 * glass master OFF — the only glass GPU work then was MainActivity's
 * UNCONDITIONAL layerBackdrop, and gating it (v14.2.9) fixed that
 * crash. So a layerBackdrop must only attach when at least one
 * effect will actually run. Non-composable so MainActivity's
 * `remember(settingsVer)` blocks and the per-screen gates can use it
 * directly; the settingsVer key makes every read live, never cached.
 * The Blur tab is a separate master with its own always-on platform
 * blur effects, so it still attaches the layer on its own.
 */
fun anyLiquidGlassTestEffectOn(prefs: PreferenceManager): Boolean =
    prefs.getBoolean(PreferenceManager.KEY_LG_TEST_BLUR, false) ||
        prefs.getBoolean(PreferenceManager.KEY_LG_TEST_HIGHLIGHT, false) ||
        prefs.getBoolean(PreferenceManager.KEY_LG_TEST_LENS, false)

/** Reactive read of the three v14.2.11 test toggles (same pattern as rememberLiquidGlassEnabled). */
@Composable
fun rememberLiquidGlassTestEffects(): LgTestEffects {
    val prefs = koinInject<PreferenceManager>()
    val settingsVer by prefs.settingsChanged.collectAsState()
    return remember(settingsVer) {
        LgTestEffects(
            blur = prefs.getBoolean(PreferenceManager.KEY_LG_TEST_BLUR, false),
            highlight = prefs.getBoolean(PreferenceManager.KEY_LG_TEST_HIGHLIGHT, false),
            lens = prefs.getBoolean(PreferenceManager.KEY_LG_TEST_LENS, false)
        )
    }
}

/**
 * The shared glass effect recipe, gated by [test]: colour matrix
 * always, blur only when the Blur test toggle is ON, lens only when
 * the Lens test toggle is ON. Used by every glass surface — the
 * shared liquidGlassSurface helper and every inline drawBackdrop
 * effects lambda (BottomBar, dropdown, FABs, dialpad buttons,
 * settings preview) — so no glass surface can run an effect the
 * test toggles say is OFF.
 */
fun BackdropEffectScope.liquidGlassEffects(
    config: LiquidGlassElementConfig,
    test: LgTestEffects
) {
    val d = density
    colorControls(brightness = config.brightness, saturation = config.saturation)
    if (test.blur && config.blurRadiusDp > 0f) blur(config.blurRadiusDp * d)
    if (test.lens) {
        lens(
            refractionHeight = config.refractionHeightDp * d,
            refractionAmount = config.refractionAmountDp * d,
            chromaticAberration = config.chromaticAberration,
            depthEffect = config.depthEffect
        )
    }
}

/**
 * The BottomBar pill's effect recipe, shared by every v14.2.5 glass
 * surface: saturation/brightness from the element config, blur, then
 * the refraction lens. (The docs tutorial also calls vibrancy(); the
 * app's own config already carries saturation 1.3–1.4, which is the
 * same job — adding both oversaturates.) v14.2.11: blur/lens gated
 * by the isolation test toggles (see LgTestEffects above).
 */
fun liquidGlassEffectBlock(
    config: LiquidGlassElementConfig,
    test: LgTestEffects
): com.coolappstore.everdialer.by.svhp.liquidglass.BackdropEffectScope.() -> Unit = {
    liquidGlassEffects(config, test)
}

/**
 * Draws the liquid-glass refraction over [backdrop] clipped to
 * [shape]. When [enabled] is false (or no backdrop) this is a no-op
 * and the caller keeps its plain background. [surfaceColor], when
 * given, is drawn on top of the refracted backdrop as the frost
 * layer (theme-aware colour at low alpha — callers pass a
 * colorScheme-derived colour, never a hardcoded one). Callers that
 * already paint their own frost (Surface/TextField container colour)
 * pass null here.
 *
 * v14.2.14 — surfaces gate (Sam's verdict, 2026-11-30 ~18:02 IST):
 * Step 0 FAILED on v14.2.13 — master ON + all three test effects
 * OFF still crashed natively on Back, even with the v14.2.13 layer
 * gate. So the layer was NOT the (only) culprit: the surfaces' own
 * drawBackdrop calls still run the glass engine (colour matrix
 * only, no shader) and that alone crashes this device's
 * RenderThread. When NO effect is actually enabled, drawBackdrop
 * is therefore NOT called at all — plain render, zero glass draw
 * path. An effect ON still draws with that effect, so the
 * per-effect Steps 1–3 stay meaningful: whichever effect's shader
 * crashes will show up on its own step.
 */
fun Modifier.liquidGlassSurface(
    backdrop: Backdrop?,
    shape: () -> Shape,
    config: LiquidGlassElementConfig,
    enabled: Boolean,
    surfaceColor: Color? = null,
    // v14.2.11 — required: the isolation test flags. No default:
    // a missed call site must fail compile, never silently run all
    // effects and confound the test.
    test: LgTestEffects
): Modifier {
    if (!enabled || backdrop == null) return this
    if (!test.blur && !test.highlight && !test.lens) return this
    return this.drawBackdrop(
        backdrop = backdrop,
        shape = shape,
        effects = liquidGlassEffectBlock(config, test),
        // v14.2.11: Highlight shader runs only when the Highlight
        // test toggle is ON; null disables it entirely.
        highlight = if (test.highlight) ({ Highlight.Default }) else null,
        shadow = null,
        onDrawSurface = if (surfaceColor != null) {
            { drawRect(surfaceColor) }
        } else {
            null
        }
    )
}

/**
 * Is the master liquid-glass switch on for this composition? The
 * v14.2.5 migration (RivoApp) turns it on once; the Settings >
 * Liquid Glass toggle can still turn it off afterwards.
 */
@Composable
fun rememberLiquidGlassEnabled(): Boolean {
    val prefs = koinInject<PreferenceManager>()
    val settingsVer by prefs.settingsChanged.collectAsState()
    return remember(settingsVer) {
        prefs.getBoolean(PreferenceManager.KEY_LIQUID_GLASS, false)
    } && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
}

/**
 * v14.2.5 — the new popup animation, everywhere it is used (Sam:
 * "popup ka animation pasand nahi, kuch alg animation de jo bdhiya
 * lge"). Enter: scale 0.92 → 1.0 + fade, 300ms spring (damping 0.8,
 * halki bounce). Exit: scale 0.96 + fade, 180ms — the dismiss is
 * delayed 180ms so the exit actually plays instead of the dialog
 * vanishing instantly. Same slots as Material3 AlertDialog, plus a
 * glass surface (global MainActivity backdrop) when liquid glass is
 * on — the dialog refracts the content behind it instead of a flat
 * solid fill.
 */
@Composable
fun GlassAlertDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable (() -> Unit)? = null,
    shape: Shape = RoundedCornerShape(28.dp)
) {
    val prefs = koinInject<PreferenceManager>()
    val settingsVer by prefs.settingsChanged.collectAsState()
    val glassOn = remember(settingsVer) {
        prefs.getBoolean(PreferenceManager.KEY_LIQUID_GLASS, false)
    } && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val backdrop = LocalLiquidGlassBackdrop.current
    val useGlass = glassOn && backdrop != null
    // v14.2.11: isolation test flags for the dialog glass surface.
    val lgTest = rememberLiquidGlassTestEffects()
    val dialogConfig = remember(settingsVer) {
        prefs.getLiquidGlassConfig(PreferenceManager.KEY_LG_DIALOG)
    }
    val frostColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f)

    // Enter animation: spring scale-up + fade on first composition.
    val scale = remember { Animatable(0.92f) }
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { scale.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) }
        launch { alpha.animateTo(1f, tween(300)) }
    }
    var dismissing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun requestDismiss() {
        if (dismissing) return
        dismissing = true
        scope.launch {
            launch { scale.animateTo(0.96f, tween(180)) }
            launch { alpha.animateTo(0f, tween(180)) }
            delay(180)
            onDismissRequest()
        }
    }

    AlertDialog(
        onDismissRequest = ::requestDismiss,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                this.alpha = alpha.value
            }
            .liquidGlassSurface(
                backdrop = backdrop,
                shape = { RoundedCornerShape(28.dp) },
                config = dialogConfig,
                enabled = useGlass,
                surfaceColor = if (useGlass) frostColor else null,
                test = lgTest
            ),
        containerColor = if (useGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = shape,
        icon = icon,
        title = title,
        text = text,
        confirmButton = confirmButton,
        dismissButton = dismissButton
    )
}

/**
 * Frost colour for glass surfaces that paint their own container
 * (Surface / TextField): the theme's container colour at 35% alpha,
 * exactly like the BottomBar pill. Drawn UNDER the glass by the
 * caller — the refracted backdrop shows through it.
 */
@Composable
fun liquidGlassFrostColor(): Color =
    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.35f)
