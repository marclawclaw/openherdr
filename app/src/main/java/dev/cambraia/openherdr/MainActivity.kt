package dev.cambraia.openherdr

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import android.graphics.Color
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import dev.cambraia.openherdr.data.BackendId
import dev.cambraia.openherdr.data.BackendKind
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.cambraia.openherdr.data.Connection
import dev.cambraia.openherdr.data.ConnectionManager
import dev.cambraia.openherdr.data.Topology
import dev.cambraia.openherdr.ui.TreeActions
import dev.cambraia.openherdr.ui.AgentScreen
import dev.cambraia.openherdr.ui.AgentsTab
import dev.cambraia.openherdr.ui.HomeScreen
import dev.cambraia.openherdr.ui.SettingsInfo
import dev.cambraia.openherdr.ui.SettingsTab
import dev.cambraia.openherdr.ui.Tab
import dev.cambraia.openherdr.ui.TabBarClearance
import dev.cambraia.openherdr.data.DeviceKey
import dev.cambraia.openherdr.data.ServerProfile
import dev.cambraia.openherdr.data.SessionFilter
import dev.cambraia.openherdr.protocol.AgentStatus
import dev.cambraia.openherdr.ui.DeviceKeyInfo
import dev.cambraia.openherdr.ui.DeviceKeyScreen
import dev.cambraia.openherdr.ui.NavViewModel
import dev.cambraia.openherdr.ui.OpenHerdrTheme
import dev.cambraia.openherdr.ui.Screen
import dev.cambraia.openherdr.ui.ServerEditorScreen
import dev.cambraia.openherdr.ui.ServersTab
import dev.cambraia.openherdr.ui.ShortcutsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val nav: NavViewModel by viewModels()

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        handle(intent)
        setContent { OpenHerdrTheme { Root(nav) } }
    }

    override fun onStart() {
        super.onStart()
        app.modelSetup.resume()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** Notification taps carry the pane that needs attention. */
    private fun handle(intent: Intent?) {
        val pane = intent?.getStringExtra(EXTRA_PANE_ID) ?: return
        intent.removeExtra(EXTRA_PANE_ID)
        val backend = runCatching { BackendId.parse(pane, "pane").first }.getOrNull()
        if (backend != null && backend.profile == app.connections.connection.value.activeProfile?.id) nav.openAgent(pane)
    }

    companion object {
        const val EXTRA_PANE_ID = "pane_id"
    }
}

@Composable
private fun Root(nav: NavViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val app = context.app
    val store by app.store.state.collectAsStateWithLifecycle()
    val connection by app.connections.connection.collectAsStateWithLifecycle()
    val snapshot by app.connections.snapshot.collectAsStateWithLifecycle()

    // Disconnected here or elsewhere (for example from the notification): drop the filter, leave the agent screen.
    LaunchedEffect(connection) {
        if (connection == Connection.Idle) {
            nav.filter = SessionFilter()
            if (nav.current is Screen.Agent) nav.home(Tab.Agents)
        }
    }

    BackHandler(enabled = nav.stack.size > 1 || nav.tab != Tab.Agents) { nav.back() }

    AnimatedContent(
        targetState = nav.current,
        transitionSpec = {
            val direction = if (nav.forward) 1 else -1
            (slideInHorizontally { it / 4 * direction } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 * direction } + fadeOut())
        },
        label = "screens",
    ) { screen -> ScreenContent(screen, nav, app, store, connection, snapshot) }
}

@Composable
private fun ScreenContent(
    screen: Screen,
    nav: NavViewModel,
    app: OpenHerdrApp,
    store: dev.cambraia.openherdr.data.StoreState,
    connection: Connection,
    snapshot: dev.cambraia.openherdr.data.Snapshot,
) {
    when (screen) {
        Screen.Home -> HomeScreen(
            tab = nav.tab,
            blocked = snapshot.agents.count { it.status == AgentStatus.Blocked },
            onTab = { nav.tab = it },
        ) { tab ->
            val connect = { profile: ServerProfile ->
                app.connect(profile)
                nav.filter = SessionFilter()
                nav.tab = Tab.Agents
            }
            when (tab) {
                Tab.Agents -> AgentsTab(
                    connection = connection,
                    snapshot = snapshot,
                    profiles = store.profiles,
                    bottomInset = TabBarClearance,
                    onConnect = connect,
                    onAddServer = { nav.push(Screen.Editor(null)) },
                    onOpenPane = { nav.push(Screen.Agent(it)) },
                    actions = remember(app) { TreeActionsImpl(app.connections) },
                    onRetry = { connection.activeProfile?.let(app::connect) },
                    onDeviceKey = { nav.push(Screen.DeviceKey) },
                    onTrust = { app.connections.trust(it) },
                    onDisconnect = { app.disconnect() },
                    rememberedDestination = { connection.activeProfile?.id?.let { app.createDefaults[it] } },
                    onDestinationUsed = { kind -> connection.activeProfile?.id?.let { app.createDefaults[it] = kind } },
                    listState = nav.treeScroll,
                    collapsed = nav.collapsed,
                    filter = nav.filter,
                    onFilter = { nav.filter = it },
                    compact = store.compact,
                )
                Tab.Servers -> ServersTab(
                    profiles = store.profiles,
                    liveId = (connection as? Connection.Connected)?.profile?.id,
                    bottomInset = TabBarClearance,
                    onConnect = connect,
                    onEdit = { nav.push(Screen.Editor(it?.id)) },
                )
                Tab.Settings -> {
                    var info by remember { mutableStateOf(SettingsInfo(null, null, BuildConfig.VERSION_NAME)) }
                    LaunchedEffect(Unit) {
                        info = withContext(Dispatchers.Default) {
                            val identity = app.deviceKey.identity()
                            SettingsInfo(
                                keyFingerprint = identity.fingerprint,
                                keyProtection = app.deviceKey.protection().label(),
                                version = BuildConfig.VERSION_NAME,
                            )
                        }
                    }
                    val model by app.modelSetup.state.collectAsStateWithLifecycle()
                    SettingsTab(
                        info = info,
                        compact = store.compact,
                        onCompact = app.store::setCompact,
                        shortcuts = store.shortcuts,
                        model = model,
                        bottomInset = TabBarClearance,
                        onDeviceKey = { nav.push(Screen.DeviceKey) },
                        onShortcuts = { nav.push(Screen.Shortcuts) },
                        onDownloadModel = app.modelSetup::download,
                        onCancelDownload = app.modelSetup::cancel,
                    )
                }
            }
        }

        is Screen.Editor -> {
            // Remembered, so that deleting the server does not show the new-server form while this screen leaves.
            val existing = remember(screen) { store.profiles.firstOrNull { it.id == screen.profileId } }
            ServerEditorScreen(
                existing = existing,
                pinned = existing?.let { store.pins[it.target.hostId] },
                authorizedKey = if (existing == null) rememberDeviceKey(app)?.authorizedKey else null,
                onSave = { app.store.upsert(it); nav.pop() },
                onDelete = { app.store.delete(it.id); nav.pop() },
                onForgetHostKey = { app.store.remove(it.target.hostId) },
                onBack = { nav.pop() },
            )
        }

        Screen.DeviceKey -> {
            var generation by remember { mutableStateOf(0) }
            DeviceKeyScreen(info = rememberDeviceKey(app, generation), onRegenerate = { generation++ }, onBack = { nav.pop() })
        }

        Screen.Shortcuts -> ShortcutsScreen(store.shortcuts, onChange = app.store::setShortcuts, onBack = { nav.pop() })

        is Screen.Agent -> key(screen.paneId) {
            val (backend, raw) = BackendId.parse(screen.paneId, "pane")
            LaunchedEffect(screen.paneId) {
                if (backend.kind == BackendKind.Tui) {
                    val old = "${backend.profile}/$raw"
                    app.dictation.migrateDestination(old, screen.paneId)
                    app.drafts.migrate(old, screen.paneId)
                    app.connections.clearUnread(screen.paneId)
                }
            }
            AgentScreen(
                paneId = screen.paneId,
                node = remember(snapshot) { Topology.find(Topology.build(snapshot), screen.paneId) },
                home = snapshot.home,
                revision = if (backend.kind == BackendKind.Tui) snapshot.tuiRevision else snapshot.revision,
                files = { app.connections.files(screen.paneId) },
                backend = backend.kind,
                tuiConnection = snapshot.tuiConnection,
                turn = snapshot.turns[screen.paneId],
                onSeen = { app.connections.markSeen(screen.paneId, it) },
                onMarkUnread = { app.connections.markUnread(screen.paneId) },
                upload = { name, bytes -> app.connections.upload(screen.paneId, name, bytes) },
                dictation = app.dictation,
                modelSetup = app.modelSetup,
                drafts = app.drafts,
                draftKey = screen.paneId,
                shortcuts = store.shortcuts,
                online = connection is Connection.Connected && backend in snapshot.backends,
                live = remember(screen.paneId, backend in snapshot.backends) { app.connections.live(screen.paneId) },
                read = { app.connections.read(it) },
                submit = { pane, text -> app.connections.submit(pane, text) },
                sendKeys = { pane, keys -> app.connections.sendKeys(pane, keys) },
                onRename = { label -> app.connections.renamePane(screen.paneId, label) },
                coreClosePlan = { app.connections.coreClosePlan(screen.paneId) },
                onClose = { app.connections.closePane(screen.paneId, it) },
                onBack = { nav.pop() },
            )
        }
    }
}

/** The device key, null while it loads. Each [generation] above 0 replaces the key with a new one. */
@Composable
private fun rememberDeviceKey(app: OpenHerdrApp, generation: Int = 0): DeviceKeyInfo? {
    var info by remember(generation) { mutableStateOf<DeviceKeyInfo?>(null) }
    LaunchedEffect(generation) {
        info = withContext(Dispatchers.Default) {
            if (generation > 0) app.deviceKey.regenerate()
            val identity = app.deviceKey.identity()
            DeviceKeyInfo(identity.authorizedKeyLine, identity.fingerprint, app.deviceKey.protection())
        }
    }
    return info
}

private class TreeActionsImpl(private val connections: ConnectionManager) : TreeActions {
    override suspend fun pendingCreates(profile: String) = connections.pendingCreates(profile)
    override suspend fun resolvePendingCreate(backend: BackendId, requestId: String) = connections.resolvePendingCreate(backend, requestId)
    override suspend fun retryPendingCreate(backend: BackendId, requestId: String) = connections.retryPendingCreate(backend, requestId)
    override suspend fun abandonPendingCreate(requestId: String) = connections.abandonPendingCreate(requestId)
    override suspend fun createWorkspace(backend: BackendId, label: String?, cwd: String?, command: String?, tuiGeneration: Long?) = connections.createWorkspace(backend, label, cwd, command, tuiGeneration)
    override suspend fun createShell(backend: BackendId, tabId: String, command: String?) = connections.createShell(backend, tabId, command)
    override suspend fun createTab(backend: BackendId, workspaceId: String, label: String?, command: String?, tuiGeneration: Long?) = connections.createTab(backend, workspaceId, label, command, tuiGeneration)
    override suspend fun createPane(backend: BackendId, targetPaneId: String, direction: String, cwd: String?, label: String?, command: String?, tuiGeneration: Long?) =
        connections.createPane(backend, targetPaneId, direction, cwd, label, command, tuiGeneration)
    override suspend fun renameWorkspace(workspaceId: String, label: String) = connections.renameWorkspace(workspaceId, label)
    override suspend fun renameTab(tabId: String, label: String) = connections.renameTab(tabId, label)
    override suspend fun closeGroup(key: String, type: String, plan: dev.cambraia.openherdr.data.GroupClosePlan) =
        connections.closeGroup(key, type, plan)
}

private fun DeviceKey.Protection.label(): String = when (this) {
    DeviceKey.Protection.StrongBox -> "StrongBox secure element"
    DeviceKey.Protection.TrustedEnvironment -> "Trusted Execution Environment"
    DeviceKey.Protection.Software -> "Software only"
    DeviceKey.Protection.Unknown -> "Unknown protection"
}
