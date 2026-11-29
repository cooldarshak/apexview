package app.apexview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

internal val F1PresetModes = listOf(LayoutMode.F1_STACK, LayoutMode.F1_WRAP_FOUR,
    LayoutMode.F1_WRAP_SEVEN, LayoutMode.F1_DOUBLE_SEVEN, LayoutMode.F1_GRID_FOUR, LayoutMode.F1_MAP_GRID)

internal fun layoutHint(mode: LayoutMode) = when (mode) {
    LayoutMode.F1_STACK -> "Main feed, vertical onboard strip and optional map slot. Designed for 4 feeds."
    LayoutMode.F1_WRAP_FOUR -> "Main feed with onboards at the right and below. Designed for 5 feeds."
    LayoutMode.F1_WRAP_SEVEN -> "Main feed, tall side strip and bottom row. Designed for 8 feeds."
    LayoutMode.F1_DOUBLE_SEVEN -> "Main feed, two-column side grid and bottom row. Designed for 8 feeds."
    LayoutMode.F1_GRID_FOUR -> "Main feed and two-column side grid. Designed for 5 feeds."
    LayoutMode.F1_MAP_GRID -> "Main feed and side grid with an optional map slot. Designed for 4 feeds."
    LayoutMode.TV -> "Broadcast-style layout with an optional timing sidebar."
    LayoutMode.GRID -> "Fit all feeds in a balanced grid."
    LayoutMode.FEATURED -> "Large main feed and smaller secondary feeds."
    LayoutMode.CUSTOM -> "Restore your saved arrangement for this screen orientation."
    else -> mode.label
}

/** A native tooltip on touch/hover, with focus help for a remote. The popup is not a focus target. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerHint(message: String, content: @Composable (Modifier) -> Unit) {
    val context = LocalContext.current
    val tv = remember(context) { context.packageManager.hasSystemFeature("android.software.leanback") }
    val state = rememberTooltipState()
    var focused by remember { mutableStateOf(false) }
    if (tv) LaunchedEffect(focused, message) {
        if (focused) {
            delay(850)
            state.show()
        } else state.dismiss()
    }
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(message, style = Type.footnote) } },
        state = state,
        focusable = false,
    ) {
        content(if (tv) Modifier.onFocusChanged { focused = it.isFocused || it.hasFocus } else Modifier)
    }
}

@Composable
internal fun LayoutPreview(mode: LayoutMode, n: Int, portrait: Boolean, tower: Boolean,
                           map: Boolean, chosen: Boolean, modifier: Modifier = Modifier) {
    val previewW = if (portrait) 540f else 960f
    val previewH = if (portrait) 960f else 540f
    val plan = remember(mode, n, portrait, tower, map) {
        if (mode.isF1Style) Layouts.withF1Panels(mode, n.coerceAtLeast(1), previewW, previewH,
            tower, map, previewW * 0.22f, previewW * 0.15f)
        else if (mode == LayoutMode.TV) Layouts.withCombinedOverlays(mode, n.coerceAtLeast(1), previewW, previewH,
            OverlayLayoutMode.DOCKED, previewW * 0.24f, previewW * 0.15f,
            towerVisible = tower, mapVisible = map)
        else {
            val empty = Area(0f, 0f, 0f, 0f)
            val base = if (tower && !portrait) Layouts.withSnapTower(mode, n.coerceAtLeast(1),
                previewW, previewH, previewW * 0.24f, previewW * 0.15f)
            else CombinedOverlayPlan(Layouts.place(mode, n.coerceAtLeast(1), previewW, previewH),
                Area(0f, 0f, previewW, previewH), empty, empty, empty, false)
            base.copy(map = if (map) base.slots.firstOrNull()?.let(Layouts::logoMapOver) ?: empty else empty)
        }
    }
    val edge = if (chosen) Color(0xFFF6D74A) else Ink.secondary
    Canvas(modifier) {
        val scale = minOf(size.width / previewW, size.height / previewH)
        val ox = (size.width - previewW * scale) / 2f
        val oy = (size.height - previewH * scale) / 2f
        fun panel(area: Area, color: Color) {
            if (area.w <= 0f || area.h <= 0f) return
            val top = Offset(ox + area.x * scale + 1f, oy + area.y * scale + 1f)
            val extent = Size((area.w * scale - 2f).coerceAtLeast(0f),
                (area.h * scale - 2f).coerceAtLeast(0f))
            drawRoundRect(color, top, extent, CornerRadius(3f))
            drawRoundRect(edge, top, extent, CornerRadius(3f), style = Stroke(1f))
        }
        plan.slots.forEachIndexed { index, slot ->
            panel(Area(slot.x, slot.y, slot.w, slot.h),
                if (index == 0) edge.copy(alpha = 0.55f) else Ink.surfaceHigh)
        }
        if (tower) panel(plan.tower, Ink.surfaceLow)
        if (map) panel(plan.map, Color(0xFF2B7564))
    }
}

/** Icon selector inspired by the F1 player. It reuses current feeds and never changes their count. */
@Composable
internal fun F1QuickLayoutBar(app: AppState, compact: Boolean = false) {
    val portrait = app.canvasSize.second >= app.canvasSize.first
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(Modifier.horizontalScroll(rememberScrollState())
            .clip(RoundedCornerShape(24.dp)).background(Ink.surface.copy(alpha = 0.93f))
            .border(1.dp, Ink.outline, RoundedCornerShape(24.dp)).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically) {
            F1PresetModes.forEach { mode ->
                val chosen = app.layoutMode == mode
                PlayerHint(layoutHint(mode)) { hint ->
                    Box(Modifier.then(hint)
                        .semantics { role = Role.RadioButton; selected = chosen; contentDescription = mode.label }
                        .pressable { app.chooseLayout(mode) }
                        .size(if (compact) 50.dp else 66.dp, 48.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (chosen) Color(0xFFF6D74A).copy(alpha = 0.16f) else Color.Transparent)
                        .border(if (chosen) 1.dp else 0.dp,
                            if (chosen) Color(0xFFF6D74A) else Color.Transparent, RoundedCornerShape(20.dp))
                        .padding(7.dp), contentAlignment = Alignment.Center) {
                        LayoutPreview(mode, app.tiles.size, portrait, app.towerOpen,
                            app.mapMode == MapMode.TRACK, chosen, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun F1PresetGallery(app: AppState) {
    Text("F1 style", style = Type.title2)
    Text("Choose an arrangement. Your current feeds, map and tower visibility are preserved.",
        style = Type.footnote, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        F1PresetModes.forEach { mode ->
            val chosen = app.layoutMode == mode
            val preferred = when (mode) {
                LayoutMode.F1_STACK, LayoutMode.F1_MAP_GRID -> 4
                LayoutMode.F1_WRAP_FOUR, LayoutMode.F1_GRID_FOUR -> 5
                else -> 8
            }
            PlayerHint(layoutHint(mode)) { hint ->
                Column(Modifier.then(hint).width(148.dp)
                    .semantics { role = Role.RadioButton; selected = chosen }
                    .pressable { app.chooseLayout(mode); app.layoutSheetOpen = false }
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (chosen) Ink.surfaceHigh else Ink.surfaceLow)
                    .border(1.dp, if (chosen) Color(0xFFF6D74A) else Ink.outline,
                        RoundedCornerShape(14.dp)).padding(10.dp)) {
                    LayoutPreview(mode, preferred, app.canvasSize.second >= app.canvasSize.first,
                        app.towerOpen, app.mapMode == MapMode.TRACK, chosen, Modifier.fillMaxWidth().height(70.dp))
                    Text(mode.label, style = Type.subhead.copy(color = Ink.primary),
                        modifier = Modifier.padding(top = 8.dp))
                    Text("Suggested: $preferred feeds", style = Type.caption)
                }
            }
        }
    }
}

@Composable
internal fun PlayerSheetTabs(options: List<String>, selected: String, onSelect: (String) -> Unit,
                             focus: androidx.compose.ui.focus.FocusRequester? = null) {
    Segments(options, selected, { it }, Modifier.fillMaxWidth()
        .horizontalScroll(rememberScrollState()).padding(vertical = 12.dp), focus, onSelect)
}

@Composable
internal fun PlayerSecondaryButton(text: String, onClick: () -> Unit) {
    val explanation = when (text) {
        "Load" -> "Load this saved layout"
        "Save" -> "Save the current feed arrangement"
        "Delete" -> "Delete this saved layout"
        "Rename" -> "Rename this saved layout"
        else -> text
    }
    PlayerHint(explanation) { hint -> SecondaryButton(text, modifier = hint, onClick = onClick) }
}

@Composable
internal fun PlayerSwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    PlayerHint(label) { hint -> SwitchRow(label, checked, hint, onChange) }
}
