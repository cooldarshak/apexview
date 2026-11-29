package app.apexview

import app.apexview.tiled.NativeStitchingSelection

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp

private val Rounded = RoundedCornerShape(14.dp)

/** What each broadcast feed is, in plain words. */
private fun describe(channel: Channel): Pair<String, String?> = when (channel.title.uppercase()) {
    "F1 LIVE" -> "F1 Live" to "Main broadcast with timing and analysis"
    "INTERNATIONAL" -> "International" to "The world feed, as shown on TV"
    "TRACKER" -> "Driver tracker" to "Every car on a live map"
    "DATA" -> "Data" to "Timing tower and gaps"
    else -> channel.title.lowercase().replaceFirstChar { it.uppercase() } to null
}

/**
 * Picks a session's feeds. Broadcast feeds first, then every driver's onboard. Picked cards turn
 * white; feeds already playing say so.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FeedPickerSheet(app: AppState, picker: FeedPicker) {
    ModalBottomSheet(
        onDismissRequest = app::closePicker,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Ink.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        // Over the viewer (adding a feed), the status bar stays hidden; while browsing it shows.
        KeepSystemBarsHidden(enabled = app.tiles.isNotEmpty() && !app.browsing)
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            // Eager FlowRow/verticalScroll used to compose all onboards
            // even when they were off-screen. Keep the same picker actions,
            // but virtualize the driver cards in keyed, adaptive lazy rows.
            BoxWithConstraints(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                val cardWidthDp = FeedPickerLayoutPolicy.cardWidthDp(maxWidth.value,
                    LocalDensity.current.fontScale)
                val columns = FeedPickerLayoutPolicy.columns(maxWidth.value,
                    LocalDensity.current.fontScale)
                val channels = picker.channels
                val broadcast = channels?.filter { it.racingNumber == null }.orEmpty()
                val onboards = channels?.filter { it.racingNumber != null }.orEmpty()
                val onboardRows = onboards.chunked(columns)
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "picker-heading") { Text(picker.title, style = Type.title2) }
                    item(key = "picker-help") {
                        Text(
                            picker.note ?: when {
                                app.layoutMode == LayoutMode.TILE_TEST ->
                                    "Tile testing: select exactly two feeds from this session. Existing feeds are already selected. Unselect extras or add a second feed, then confirm."
                                app.singleFeedPlan -> "Your F1 TV plan may only play one feed at a time. Watching several at once needs F1 TV Premium."
                                app.tiles.isEmpty() -> "Pick up to ${app.feedSelectionLimit} feeds in ${app.settings.decoderMode.label.lowercase()} mode. You can switch feeds while watching."
                                else -> "Feeds on screen are already picked. Unpick one to make room for another."
                            },
                            style = Type.footnote.copy(color = if (picker.note != null || app.singleFeedPlan) Ink.primary else Ink.secondary),
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    when {
                        picker.error != null -> item(key = "picker-error") {
                            Text(picker.error!!, style = Type.subhead, modifier = Modifier.padding(vertical = 24.dp))
                        }
                        channels == null -> item(key = "picker-loading") {
                            Text("Loading feeds…", style = Type.subhead, modifier = Modifier.padding(vertical = 24.dp))
                        }
                        else -> {
                            if (broadcast.isNotEmpty()) {
                                item(key = "broadcast-heading") {
                                    Text("Broadcast", style = Type.headline, modifier = Modifier.padding(top = 24.dp))
                                }
                                item(key = "broadcast-feeds") {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        broadcast.forEach { channel ->
                                            val (name, about) = describe(channel)
                                            PickCard(app, picker, channel, Modifier.widthIn(min = 150.dp, max = 220.dp)) { onColor ->
                                                Text(name, style = Type.headline.copy(color = onColor))
                                                about?.let { Text(it, style = Type.footnote.copy(color = onColor.copy(alpha = 0.65f))) }
                                            }
                                        }
                                    }
                                }
                            }
                            if (onboardRows.isNotEmpty()) {
                                item(key = "onboard-heading") {
                                    Text("Onboards", style = Type.headline, modifier = Modifier.padding(top = 24.dp))
                                }
                                items(
                                    count = onboardRows.size,
                                    key = { i -> "onboard-row-${onboardRows[i].first().racingNumber}" },
                                    contentType = { "onboard-row" },
                                ) { i ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        onboardRows[i].forEach { channel ->
                                            PickCard(app, picker, channel, Modifier.width(cardWidthDp.dp)) { onColor ->
                                                Text(
                                                    "${channel.racingNumber}",
                                                    style = Type.title1.copy(color = channel.teamColor?.let { Color(it) } ?: onColor),
                                                )
                                                Text(channel.tla ?: "", style = Type.headline.copy(color = onColor))
                                                Text(channel.driverName ?: "", style = Type.caption.copy(color = onColor.copy(alpha = 0.65f)), maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }
                            item(key = "picker-bottom-space") { Spacer(Modifier.height(16.dp)) }
                        }
                    }
                }
            }

            val adds = picker.selected.size
            val drops = picker.removing.size
            // On air and nothing playing: where to start is chosen before anything shows, so
            // joining late never shows how it's gone.
            if (picker.live && app.tiles.isEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SecondaryButton("From the start", Modifier.weight(1f)) { if (adds > 0) app.watchPicked(fromStart = true) }
                    PrimaryButton("Watch live", modifier = Modifier.weight(1f), enabled = adds > 0) { app.watchPicked() }
                }
                return@Column
            }
            val tileTest = app.layoutMode == LayoutMode.TILE_TEST
            val picked = app.pickedCount(picker)
            PrimaryButton(
                when {
                    tileTest && picked == 2 -> "Test these 2 feeds"
                    tileTest -> "Choose exactly 2 feeds ($picked/2)"
                    adds == 0 && drops == 0 -> "Pick a feed"
                    app.tiles.isEmpty() -> if (adds == 1) "Watch 1 feed" else "Watch $adds feeds"
                    drops == 0 -> if (adds == 1) "Add 1 feed" else "Add $adds feeds"
                    adds == 0 -> if (drops == 1) "Remove 1 feed" else "Remove $drops feeds"
                    else -> "Update feeds"
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                enabled = if (tileTest) picker.channels != null && picked == 2 else adds > 0 || drops > 0,
                onClick = { app.watchPicked() },
            )
        }
    }
}

@Composable
private fun PickCard(
    app: AppState,
    picker: FeedPicker,
    channel: Channel,
    modifier: Modifier,
    content: @Composable (onColor: Color) -> Unit,
) {
    val playing = app.isPlaying(picker.contentId, channel)
    val dropping = channel in picker.removing
    // On screen counts as picked until unpicked.
    val picked = channel in picker.selected || (playing && !dropping)
    val reducedMotion = LocalReduceMotion.current
    val background by animateColorAsState(
        if (picked) Ink.accent.copy(alpha = 0.30f)
        else MaterialTheme.colorScheme.surfaceContainerHigh,
        tween(if (reducedMotion) 0 else Motion.PRESS_MS * 2, easing = EaseOut), label = "pick")
    Box(
        modifier
            // F1 feeds are multiselect options. Expose the checked state to
            // TalkBack and keep the existing single D-pad press target.
            .semantics { role = Role.Checkbox; toggleableState = ToggleableState(picked) }
            .pressable { app.togglePick(channel) }
            .clip(RoundedCornerShape(22.dp))
            .background(background)
            .padding(16.dp)
    ) {
        Column { content(Ink.primary) }
        when {
            playing && !dropping -> Text("On", style = Type.caption,
                modifier = Modifier.align(Alignment.TopEnd))
            dropping -> Text("Off", style = Type.caption,
                modifier = Modifier.align(Alignment.TopEnd))
            picked -> Icon(Icons.Rounded.Check, "Selected feed", tint = Ink.primary,
                modifier = Modifier.align(Alignment.TopEnd).size(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TvCastingMenu(app: AppState) {
    val firstAction = remember { androidx.compose.ui.focus.FocusRequester() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun choose(action: () -> Unit) {
        app.tvCastingMenuOpen = false
        action()
    }
    ModalBottomSheet(
        onDismissRequest = { app.tvCastingMenuOpen = false },
        sheetState = sheetState,
        containerColor = Ink.background,
    ) {
        androidx.compose.runtime.LaunchedEffect(sheetState.currentValue) {
            if (app.isTv && sheetState.currentValue == androidx.compose.material3.SheetValue.Expanded) {
                firstAction.requestFocus()
            }
        }
        Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Group("TV casting", footer = "Pitwall TV connects over your local network. Compatible replays use the phone layout and one TV video decoder. Your device handles screen mirroring.") {
                SettingRow("Receive from phone", onClick = { choose(app::openTvReceiver) },
                    modifier = Modifier.focusRequester(firstAction))
                SettingRow("Find a TV", onClick = { choose(app::openCastPicker) })
                SettingRow("Screen mirroring / Smart View", onClick = { choose(app::openMiracast) })
            }
        }
    }
}

// Settings.

@Composable
private fun Group(title: String, footer: String? = null, content: @Composable () -> Unit) {
    Column(Modifier.widthIn(max = 860.dp).fillMaxWidth()) {
        Text(title, style = Type.headline.copy(color = Ink.primary, fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(start = 32.dp, end = 20.dp, top = 28.dp, bottom = 12.dp))
        Column(
            Modifier.padding(horizontal = 20.dp).fillMaxWidth()
                .clip(androidx.compose.material3.MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(vertical = 8.dp)
        ) { content() }
        footer?.let {
            Text(it, style = Type.footnote, modifier = Modifier.padding(start = 36.dp, end = 36.dp, top = 8.dp))
        }
    }
}

@Composable
private fun SettingRow(label: String, value: String? = null, valueColor: Color = Ink.secondary,
    onClick: (() -> Unit)? = null, modifier: Modifier = Modifier, selected: Boolean = false,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .then(if (onClick != null) Modifier.pressable(scaleTo = 0.99f, onClick = onClick) else Modifier)
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
                else Color.Transparent)
            .heightIn(min = 60.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = Type.body, modifier = Modifier.weight(1f))
        value?.let { Text(it, style = Type.body.copy(color = valueColor)) }
        trailing?.invoke()
    }
}

/** Backwards-compatible signature: callers may pass a callback or trailing lambda. */
@Composable
internal fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    SwitchRow(label, checked, modifier = Modifier, onChange = onChange)

/** Caption sheets may attach their own initial TV FocusRequester without a second focus target. */
@Composable
internal fun SwitchRow(
    label: String, checked: Boolean, modifier: Modifier,
    onChange: (Boolean) -> Unit,
) {
    // A single toggleable focus target, not a clickable row containing a second
    // unlabeled focusable Switch. TalkBack and TCL D-pad both announce one control.
    Row(
        modifier.fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .tvFocusRing()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 60.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = Type.body, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.clearAndSetSemantics {},
            colors = SwitchDefaults.colors(
                checkedTrackColor = Ink.accent,
                checkedThumbColor = Color.White,
                uncheckedTrackColor = Ink.surfaceHigh,
                uncheckedThumbColor = Color.White,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

@Composable
internal fun ChoiceRow(label: String, chosen: Boolean, onClick: () -> Unit) {
    // A selected tint alone is not enough: screen readers and remote users
    // need the same explicit single-select state as segmented Material controls.
    SettingRow(
        label, onClick = onClick, selected = chosen,
        modifier = Modifier.semantics { role = Role.RadioButton; selected = chosen },
    ) {
        if (chosen) {
            Box(Modifier.size(26.dp).clip(androidx.compose.foundation.shape.CircleShape)
                .background(Ink.accent), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun SettingsScreen(app: AppState) {
    val s = app.settings
    val list = rememberLazyListState()
    val density = LocalDensity.current
    // The large title is about 50dp tall: the bar fills over its first half and takes the title over.
    val scrolled by remember {
        derivedStateOf { if (list.firstVisibleItemIndex > 0) Float.MAX_VALUE else list.firstVisibleItemScrollOffset.toFloat() }
    }
    val span = with(density) { 50.dp.toPx() }
    val page = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    Box(Modifier.fillMaxSize().background(Ink.background)) {
    LazyColumn(Modifier.fillMaxSize().underTopBar(page), state = list,
        horizontalAlignment = Alignment.CenterHorizontally) {
        item {
            Spacer(Modifier.statusBarsPadding().height(BrowseLayoutPolicy.topBarHeightDp(density.fontScale).dp))
            Text("Settings", style = Type.largeTitle,
                modifier = Modifier.widthIn(max = 860.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp))
        }
        item {
            Group("Account") {
                SettingRow("F1 TV", app.tier.lowercase().replaceFirstChar { it.uppercase() })
                SettingRow("Manage F1 TV account", onClick = app::openAccountPage) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Opens in your browser", tint = Ink.secondary, modifier = Modifier.size(18.dp))
                }
                SettingRow("Sign out", onClick = app::signOut, trailing = null)
            }
        }
        item {
            Group("Video decoder", footer = "Your choice is remembered. Single decoder needs compatible archive feeds from one session. If activation fails, source video playback stays stopped until you retry or switch modes.") {
                DecoderMode.entries.forEach { mode ->
                    ChoiceRow(mode.label, s.decoderMode == mode) { app.setDecoderPreference(mode) }
                }
                if (s.decoderMode == DecoderMode.SINGLE && app.decoderMode == DecoderMode.MULTIPLE && app.tiles.isNotEmpty()) {
                    Text("The current stream is using normal playback. The saved choice will be tried again for the next compatible selection.",
                        style = Type.footnote, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp))
                }
            }
        }
        item {
            Group("Playback", footer = "Caption changes apply immediately to the selected feed; available languages depend on F1's source.") {
                Text("Commentary", style = Type.footnote, modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 2.dp))
                Settings.COMMENTARY.forEach { (code, name) ->
                    ChoiceRow(name, s.commentary == code) { s.updateCommentary(code) }
                }
                Spacer(Modifier.height(6.dp))
                SwitchRow("Closed captions", s.subtitles, app::setCaptionsEnabled)
                SwitchRow("Stream stats on tiles", s.showStats, s::updateShowStats)
            }
        }
        item {
            Group("Onboards", footer = "The speed in the corner of each onboard, from F1's car data.") {
                ChoiceRow("mph", s.speedUnit == Settings.MPH) { s.updateSpeedUnit(Settings.MPH) }
                ChoiceRow("km/h", s.speedUnit == Settings.KMH) { s.updateSpeedUnit(Settings.KMH) }
            }
        }
        item {
            Group(
                "Live races",
                footer = "With 6 laps to go in a live Grand Prix, a note offers to open F1's Driver of the Day vote.",
            ) {
                SwitchRow("Driver of the Day reminder", s.votePrompt, s::updateVotePrompt)
            }
        }
        item {
            Group(
                "Track map",
                footer = "How far the map runs behind the picture. F1 stamps its video about 7 seconds after its timing data.",
            ) {
                SwitchRow("Select driver dots", app.settings.mapDriverSelection, app.settings::updateMapDriverSelection)
                SettingRow("Timing offset", "%+.0f s".format(app.mapOffsetMs / 1000f))
                SettingRow("Reset to −7 s", onClick = { app.nudgeMapOffset(-7_000L - app.mapOffsetMs) })
            }
        }
        item {
            Group(
                "Advanced",
                footer = if (app.isTv) {
                    "Software DRM requests Widevine L3. With it off, F1 uses the TV's Widevine hardware security level. " +
                        "The app keeps each feed on the matching video surface and limits active TV video decoders to the device's reported capacity."
                } else {
                    "Software DRM requests Widevine L3. It can allow more simultaneous feeds on some devices; switch it off to use hardware-secure playback."
                },
            ) {
                Text(
                    if (app.isTv) "For multifeed TV playback, start with one decoder and 540p secondary feeds. If buffering persists, reduce secondary quality first. Try normal DRM negotiation; use L3 only if authorized playback requires it."
                    else "For multifeed phone playback, try one decoder and 1× first. At 1.5×, higher output cadence depends on the actual display refresh, temperature and rendering health.",
                    style = Type.footnote, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                SwitchRow("Temperature-based playback adjustments", s.thermalPlaybackAdaptation,
                    app::setThermalPlaybackAdaptation)
                Text("ON automatically adjusts playback when the device heats up. OFF disables only Pitwall's temperature-based adjustments, and may increase heat and power use. Android hardware thermal protection remains active.",
                    style = Type.footnote, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                SwitchRow("Software DRM", s.softwareDrm, s::updateSoftwareDrm)
                SwitchRow(NativeStitchingSelection.LABEL,
                    s.nativeRustStitching, app::setNativeStitchingPreference)
                Text(
                    if (s.nativeRustStitching)
                        "Requested: Rust for supported stitching, commentary processing and timing overlays. Existing Android decoding and DRM remain unchanged. Playback diagnostics report actual engines and fallback reasons."
                    else "OFF uses JVM processing for stitching, commentary and timing overlays. Shared rendering improvements remain active.",
                    style = Type.footnote, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                Text("Stream type", style = Type.footnote, modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 2.dp))
                F1TvApi.PLATFORMS.forEach { platform ->
                    val name = platform.lowercase().split('_').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
                        .replace("Dash", "DASH").replace("Hls", "HLS")
                    ChoiceRow(if (platform == "WEB_DASH") "$name (default)" else name, s.platform == platform) {
                        app.choosePlatform(platform)
                    }
                }
            }
        }
        item {
            Group("Diagnostics", footer = "Records app and playback logs to Download/Pitwall while the app runs. Files rotate at 5 MB. Full system logs require ADB. Logs stay on this device.") {
                SwitchRow("Enable diagnostic logs", s.diagnosticLogging, s::updateDiagnosticLogging)
                SwitchRow("Experimental clear-video SurfaceView (A/B)",
                    s.clearSceneSurfaceExperiment, s::updateClearSceneSurfaceExperiment)
                Text(
                    "OFF keeps the proven TextureView. ON tests independent clear-video SurfaceView. " +
                        "Cast, replay clipping and external-display capture automatically use TextureView. " +
                        "Secure Widevine output is unchanged.",
                    style = Type.footnote, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                SwitchRow("Composed HEVC low-latency decoder (A/B)",
                    s.decoderLowLatencyTrial, s::updateDecoderLowLatencyTrial)
                SwitchRow("Independent texture latch (A/B)",
                    s.independentTextureLatch, s::updateIndependentTextureLatch)
                Text(
                    "Apply on the next playback. Low latency is tried only on supported clear hardware HEVC; " +
                        "a rejected configuration retries the original codec. Disabling the independent latch " +
                        "uses one EGL context with the same renderer and protection. Compare identical feeds and quality.",
                    style = Type.footnote, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                SwitchRow("Compact clear archive atlas (A/B)",
                    s.compactClearAtlasTrial, s::updateCompactClearAtlasTrial)
                Text("Experimental. Enable diagnostic logs and choose OFF or ON before opening a replay. On the working local clear single-decoder scene, use the refresh action (Apply atlas A/B setting). " +
                    "Uses a smaller atlas only with matching source parameter sets and the exact existing hardware codec. " +
                    "Leave OFF for the baseline. No source quality change.",
                    style = Type.footnote, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                SwitchRow("Clear archive in-flight safety guard (A/B)",
                    s.archiveInFlightGuardTrial, s::updateArchiveInFlightGuardTrial)
                Text("Next playback only. Restores normal loading when selected delivery becomes stale or slow; " +
                    "does not lower buffer floors. Leave off for the existing baseline comparison.",
                    style = Type.footnote, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                SwitchRow("Steady archive free-block trim (A/B)",
                    s.steadyArchiveFreeTrimTrial, s::updateSteadyArchiveFreeTrimTrial)
                Text("Clear archive buffer budget (A/B)", style = Type.footnote,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                for (mib in listOf(36, 48, 55)) {
                    ChoiceRow("$mib MiB" + if (mib == 55) " (existing default)" else " (trial)",
                        s.archiveSoftBudgetMiB == mib) { s.updateArchiveSoftBudgetMiB(mib) }
                }
                Text("Next playback only. Soft admission threshold; startup, rebuffering, " +
                    "selected quality and measured safe time coverage take priority.",
                    style = Type.footnote, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                SettingRow("Log status", DiagnosticLogs.status)
            }
        }
        item {
            Group("Updates", footer = "Apexview checks for a new version each time it opens.") {
                SettingRow("Check for updates", onClick = app.updater::checkNow)
            }
        }
        item {
            val context = androidx.compose.ui.platform.LocalContext.current
            Group(
                "Help",
                footer = "Opens a GitHub issue with your app version and phone model filled in. Nothing is sent until you submit it.",
            ) {
                SettingRow("Report a problem", onClick = { CrashReports.reportProblem(context) })
            }
        }
        item {
            Text(
                "Apexview ${BuildConfig.VERSION_NAME} · built ${BuildConfig.BUILT_AT}",
                style = Type.caption,
                modifier = Modifier.widthIn(max = 860.dp).fillMaxWidth().padding(start = 36.dp, top = 28.dp, bottom = 40.dp),
            )
        }
    }
    TopBar(
        title = "Settings",
        fill = { (scrolled / span).coerceIn(0f, 1f) },
        titleIn = { ((scrolled - span * 0.6f) / (span * 0.4f)).coerceIn(0f, 1f) },
        leading = { backdrop -> GlyphButton(Icons.Rounded.ArrowBackIosNew, "Back", backdrop = backdrop) { app.back() } },
        below = page,
    )
    }
}

/**
 * Shown when the account signed in has no F1 TV plan with video, so nothing would play. Says
 * why, and how US viewers with Apple TV get Premium onto their F1 TV account: by linking their
 * Apple account to it on F1 TV. Offers F1 TV's site, or signing in with another account.
 */
@Composable
fun PlanPrompt(app: AppState) {
    if (!app.planPromptOpen) return
    androidx.compose.ui.window.Dialog(onDismissRequest = { app.closePlanPrompt(false) }) {
        Column(
            Modifier
                .widthIn(max = 460.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
                .background(Ink.surface)
                .padding(24.dp)
        ) {
            val context = androidx.compose.ui.platform.LocalContext.current
            Text("This account can't play video yet", style = Type.title2)
            Text(
                "You're signed in, but this F1 TV account doesn't have a plan that includes video, so F1 won't stream anything to it.",
                style = Type.subhead,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(
                "Get F1 TV Premium with Apple TV in the US? Link your Apple account to this F1 TV account on F1 TV's website or app (look for Activate). Once your F1 account shows Premium, reopen Apexview.",
                style = Type.subhead,
                modifier = Modifier.padding(top = 10.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            ) {
                SecondaryButton("Open F1 TV") {
                    context.startActivity(
                        android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://f1tv.formula1.com"))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
                PrimaryButton("OK") { app.closePlanPrompt(false) }
            }
            Text(
                "Use another account",
                style = Type.subhead,
                modifier = Modifier.align(Alignment.End).pressable { app.closePlanPrompt(true) }.padding(top = 14.dp),
            )
        }
    }
}
