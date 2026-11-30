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
 * The BottomBar pill's effect recipe, shared by every v14.2.5 glass
 * surface: saturation/brightness from the element config, blur, then
 * the refraction lens. (The docs tutorial also calls vibrancy(); the
 * app's own config already carries saturation 1.3–1.4, which is the
 * same job — adding both oversaturates.)
 */
fun liquidGlassEffectBlock(
    config: LiquidGlassElementConfig
): com.coolappstore.everdialer.by.svhp.liquidglass.BackdropEffectScope.() -> Unit = {
    val d = density
    colorControls(brightness = config.brightness, saturation = config.saturation)
    if (config.blurRadiusDp > 0f) blur(config.blurRadiusDp * d)
    lens(
        refractionHeight = config.refractionHeightDp * d,
        refractionAmount = config.refractionAmountDp * d,
        chromaticAberration = config.chromaticAberration,
        depthEffect = config.depthEffect
    )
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
 */
fun Modifier.liquidGlassSurface(
    backdrop: Backdrop?,
    shape: () -> Shape,
    config: LiquidGlassElementConfig,
    enabled: Boolean,
    surfaceColor: Color? = null
): Modifier {
    if (!enabled || backdrop == null) return this
    return this.drawBackdrop(
        backdrop = backdrop,
        shape = shape,
        effects = liquidGlassEffectBlock(config),
        highlight = { Highlight.Default },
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
                surfaceColor = if (useGlass) frostColor else null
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
