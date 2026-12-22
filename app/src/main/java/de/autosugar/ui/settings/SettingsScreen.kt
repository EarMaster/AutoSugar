package de.autosugar.ui.settings

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import de.autosugar.BuildConfig
import de.autosugar.R
import de.autosugar.car.GlucoseAlertManager
import de.autosugar.car.GlucoseMonitorService
import de.autosugar.car.MonitorStarter
import de.autosugar.data.model.NightscoutProfile
import kotlinx.coroutines.launch

// Items before the profile list in the LazyColumn (AutoStartSection + Divider), plus the
// alerts-blocked banner and the Active source row with its divider when they are showing.
// Drag-and-drop maps list indices to profile indices through this, so it has to follow both.
private const val HEADER_COUNT = 2
private const val ACTIVE_SOURCE_ROWS = 2

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onAddProfile: () -> Unit,
    onEditProfile: (String) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val profiles by viewModel.profiles.collectAsState()
    val autoStart by viewModel.autoStartWithAndroidAuto.collectAsState()
    val activeChoice by viewModel.activeProfileChoice.collectAsState()
    val autoStartScope = rememberCoroutineScope()

    val lazyListState = rememberLazyListState()
    val localProfiles = remember { mutableStateListOf<NightscoutProfile>() }
    var isDragging by remember { mutableStateOf(false) }

    val context = LocalContext.current
    var alertsDeliverable by remember { mutableStateOf(true) }

    // Notifications can be switched off long after alerts were enabled — by hand, or by Android
    // revoking permissions for an app that has not been opened in months. Re-check on every resume
    // so the banner also clears the moment the user comes back from the system settings screen.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                alertsDeliverable = GlucoseAlertManager.alertsDeliverable(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Only a source that is actually shown in the car can raise an alert, so a disabled one
    // being unable to notify is not worth warning about.
    val showAlertsBlocked =
        !alertsDeliverable && localProfiles.any { it.enabled && it.alertsEnabled }
    val headerCount = HEADER_COUNT +
        (if (showAlertsBlocked) 1 else 0) +
        (if (activeChoice != null) ACTIVE_SOURCE_ROWS else 0)

    // Keep local list in sync with repository, but not during an active drag
    LaunchedEffect(profiles) {
        if (!isDragging) {
            localProfiles.clear()
            localProfiles.addAll(profiles)
        }
    }

    // One instance for the screen's lifetime: the long-press gesture below is keyed on Unit and
    // keeps the instance from the first touch, so the header count has to change inside it
    // rather than by creating a new one when the Active source row appears or disappears.
    val dragState = remember(lazyListState) {
        DragDropState({ lazyListState.layoutInfo.visibleItemsInfo }, headerCount) { from, to ->
            val item = localProfiles.removeAt(from)
            localProfiles.add(to, item)
        }
    }
    SideEffect { dragState.headerCount = headerCount }

    // Bars plus the camera cutout, which sits at the side in landscape.
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val layoutDirection = LocalLayoutDirection.current

    Scaffold(
        contentWindowInsets = insets,
        topBar = {
            TopAppBar(
                windowInsets = insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
                title = { Text(stringResource(R.string.label_settings)) }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddProfile,
                modifier = Modifier
                    // Scaffold keeps the button clear of the bottom inset only.
                    .windowInsetsPadding(insets.only(WindowInsetsSides.End))
                    .padding(bottom = 8.dp) // Extra spacing from nav bar
            ) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.btn_add_profile))
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { offset ->
                            isDragging = true
                            dragState.onDragStart(offset.y - padding.calculateTopPadding().toPx())
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            dragState.onDrag(dragAmount.y)
                        },
                        onDragEnd = {
                            isDragging = false
                            dragState.onDragEnd()
                            // Only persist if the order actually changed (a long-press on empty
                            // space or a drag that ended where it started should not write).
                            if (localProfiles.map { it.id } != profiles.map { it.id }) {
                                viewModel.saveOrder(localProfiles.toList())
                            }
                        },
                        onDragCancel = {
                            isDragging = false
                            dragState.onDragEnd()
                            localProfiles.clear()
                            localProfiles.addAll(profiles)
                        },
                    )
                }
        ) {
            LazyColumn(
                state = lazyListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = padding.calculateTopPadding() + 16.dp,
                    bottom = padding.calculateBottomPadding() + 80.dp, // Space for FAB
                    start = padding.calculateStartPadding(layoutDirection) + 16.dp,
                    end = padding.calculateEndPadding(layoutDirection) + 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (showAlertsBlocked) {
                    item {
                        AlertsBlockedBanner(onOpenSettings = { openNotificationSettings(context) })
                    }
                }
                item {
                    AutoStartSection(
                        checked = autoStart,
                        onCheckedChange = { enabled ->
                            autoStartScope.launch {
                                viewModel.setAutoStartWithAndroidAuto(enabled).join()
                                // Turning it on starts monitoring now; turning it off lets a running
                                // monitor decide whether it is still needed (a widget may keep it).
                                if (enabled) MonitorStarter.startIfWanted(context)
                                else GlucoseMonitorService.reevaluate(context)
                            }
                        },
                    )
                }
                item { HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp)) }
                activeChoice?.let { choice ->
                    item {
                        ActiveSourceSection(choice = choice, onSelect = { viewModel.setActiveProfile(it) })
                    }
                    item { HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp)) }
                }
                if (localProfiles.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.label_no_sources),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                } else {
                    itemsIndexed(localProfiles, key = { _, p -> p.id }) { index, profile ->
                        val isDraggingThis = index == dragState.draggingIndex
                        ProfileCard(
                            profile = profile,
                            isDragging = isDraggingThis,
                            modifier = Modifier
                                .zIndex(if (isDraggingThis) 1f else 0f)
                                .graphicsLayer {
                                    translationY = if (isDraggingThis) dragState.dragOffset else 0f
                                    shadowElevation = if (isDraggingThis) 16f else 0f
                                },
                            onEnabledToggled = { enabled ->
                                viewModel.setProfileEnabled(profile.id, enabled)
                            },
                            onClick = { onEditProfile(profile.id) },
                        )
                    }
                }
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.label_app_version, BuildConfig.VERSION_NAME),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlertsBlockedBanner(onOpenSettings: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.Warning, contentDescription = null)
                Text(
                    text = stringResource(R.string.label_alerts_blocked_title),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            Text(
                text = stringResource(R.string.label_alerts_blocked_text),
                style = MaterialTheme.typography.bodySmall,
            )
            Button(
                onClick = onOpenSettings,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text(stringResource(R.string.btn_open_notification_settings))
            }
        }
    }
}

@Composable
private fun ProfileCard(
    profile: NightscoutProfile,
    isDragging: Boolean,
    modifier: Modifier = Modifier,
    onEnabledToggled: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    val elevation by animateDpAsState(
        targetValue = if (isDragging) 8.dp else 0.dp,
        label = "cardElevation",
    )
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = elevation),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // A disabled source stays in the list, and editable, but is dimmed to match the
            // fact that the car cannot see it.
            val contentAlpha = if (profile.enabled) 1f else 0.38f
            Icon(
                painter = painterResource(profile.icon.resId),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = profile.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
                    )
                    if (profile.alertsEnabled) {
                        Icon(
                            imageVector = Icons.Default.Notifications,
                            contentDescription = stringResource(R.string.label_alerts_on),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = contentAlpha),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Text(
                    text = profile.baseUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                    maxLines = 1,
                )
            }
            Switch(
                checked = profile.enabled,
                onCheckedChange = onEnabledToggled,
            )
        }
    }
}

/** The row that picks the profile the widget and the car show; a tap opens the enabled profiles. */
@Composable
private fun ActiveSourceSection(choice: ActiveProfileChoice, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = true }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.label_active_source),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        // The menu anchors to its parent's bounds, so it sits in the same Box as the current
        // value: it opens under the value the user tapped, not at the row's start.
        Box {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    painter = painterResource(choice.active.icon.resId),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Text(choice.active.displayName, style = MaterialTheme.typography.bodyLarge)
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                choice.options.forEach { profile ->
                    DropdownMenuItem(
                        text = { Text(profile.displayName) },
                        leadingIcon = { Icon(painterResource(profile.icon.resId), contentDescription = null) },
                        onClick = {
                            expanded = false
                            onSelect(profile.id)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AutoStartSection(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.label_auto_start), style = MaterialTheme.typography.titleSmall)
            Text(
                text = stringResource(R.string.label_auto_start_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
