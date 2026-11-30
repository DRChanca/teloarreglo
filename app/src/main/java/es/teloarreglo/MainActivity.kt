package es.teloarreglo

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import es.teloarreglo.search.currentLocation
import es.teloarreglo.search.hasLocationPermission
import kotlinx.coroutines.CompletableDeferred
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import kotlinx.coroutines.launch
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import es.teloarreglo.identity.AccessError
import es.teloarreglo.identity.AccessStage
import es.teloarreglo.home.HomeStatus
import es.teloarreglo.identity.AccountNameStatus
import es.teloarreglo.identity.ContactPhoneStatus

/** How often the open app compares the notification permission with what the server knows (a local check). */
private const val PUSH_PERMISSION_CHECK_MS = 10_000L

class MainActivity : AppCompatActivity() {
    private var permissionAnswer: CompletableDeferred<Boolean>? = null
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        permissionAnswer?.complete(granted.values.any { it })
        permissionAnswer = null
    }

    /** Asks for location only when the user starts a nearby search. Approximate is enough. */
    private suspend fun ensureLocationPermission(): Boolean {
        if (hasLocationPermission(this)) return true
        val answer = CompletableDeferred<Boolean>().also { permissionAnswer = it }
        permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        return answer.await()
    }
    private val app get() = application as TeloarregloApplication

    /** Notification permission (#32): asked from the notices screen; if refused before, opens system settings. */
    private suspend fun ensureNotificationPermission() {
        if (es.teloarreglo.notices.notificationPermissionGranted(this)) return
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            val answer = CompletableDeferred<Boolean>().also { permissionAnswer = it }
            permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            if (answer.await() && es.teloarreglo.notices.notificationPermissionGranted(this)) return
        }
        startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName))
    }

    /**
     * Times the app came back to the foreground and re-checked the session. A connected account stays connected
     * through that check (so the open screen is kept), and the reads that used to follow it run again on this key.
     */
    private val returns = mutableIntStateOf(0)
    /** Set when the activity is opened from a push notification. */
    private val openNotices = mutableStateOf(false)
    /** Conversation and notice of a push that leads straight to an appointment (#77), until it is opened. */
    private val openFromPushConversation = mutableStateOf<Pair<String, String?>?>(null)
    /** Appointment whose client «Llamar» of the call notice (#81) calls, handled with [openFromPushConversation]. */
    private val callFromPush = mutableStateOf<String?>(null)

    private fun readPushTarget(intent: Intent?) {
        if (intent?.getBooleanExtra(es.teloarreglo.notices.EXTRA_OPEN_NOTICES, false) != true) return
        openNotices.value = true
        openFromPushConversation.value = intent.getStringExtra(es.teloarreglo.notices.EXTRA_OPEN_CONVERSATION)
            ?.let { it to intent.getStringExtra(es.teloarreglo.notices.EXTRA_NOTICE_ID) }
        callFromPush.value = intent.getStringExtra(es.teloarreglo.notices.EXTRA_CALL_APPOINTMENT)
        // Handled once: recreating the activity must not open the dialer again.
        intent.removeExtra(es.teloarreglo.notices.EXTRA_CALL_APPOINTMENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Start splash with the woodpecker (#58); animated only on a cold start.
        installStartSplash(coldStart = savedInstanceState == null)
        // Bars drawn by the app: their icons follow the active light/dark theme (#45).
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // After a configuration change the link was already handled; codes are single use.
        if (savedInstanceState == null) handleAuthLink(intent)
        readPushTarget(intent)
        // One theme for the whole app, following the system light/dark mode (#45).
        setContent { TeloTheme {
            // Selected tab and open subscreen (#46), kept across recreation.
            var nav by rememberSaveable(stateSaver = Navigation.saver) { mutableStateOf(Navigation()) }
            var unreadNotices by remember { mutableIntStateOf(0) }
            var unreadChats by remember { mutableIntStateOf(0) }
            val app = application as TeloarregloApplication
            val access by app.identity.state.collectAsStateWithLifecycle()
            var knownOwner by rememberSaveable { mutableStateOf<String?>(null) }
            LaunchedEffect(access) {
                if (access.stage != AccessStage.CHECKING) knownOwner = access.account?.professionalProfileId
            }
            val owner = if (access.stage == AccessStage.CHECKING) knownOwner else access.account?.professionalProfileId
            // An email link (new password or invalid link) must be answered on the account screen.
            val emailLinkPending = access.stage == AccessStage.RECOVERING_PASSWORD ||
                access.error == AccessError.LINK_INVALID
            // Home address (#37): mandatory once the server confirms a connected account has none.
            val homeSession = app.homeSession
            val homeStatus by (homeSession?.status ?: remember { kotlinx.coroutines.flow.MutableStateFlow(HomeStatus.Unknown) })
                .collectAsStateWithLifecycle()
            val connectedUser = access.account?.userId?.takeIf { access.stage == AccessStage.CONNECTED }
            // Notices (#32): this device follows the signed-in account; the unread count is read from the server.
            val returned by returns
            LaunchedEffect(access.stage == AccessStage.CHECKING, connectedUser, returned) {
                if (access.stage != AccessStage.CHECKING) app.push?.sync(connectedUser)
            }
            // The notification permission may change with the app open (another permission dialog, or from outside the
            // app): the server must hear of it then, not only when the app next comes back to the foreground.
            LaunchedEffect(connectedUser) {
                if (connectedUser == null) return@LaunchedEffect
                lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                    while (true) {
                        kotlinx.coroutines.delay(PUSH_PERMISSION_CHECK_MS)
                        app.push?.followPermission()
                    }
                }
            }
            LaunchedEffect(connectedUser, nav.tab, nav.conversation?.id, returned) {
                // The app is open on this account: its conversations reached this device (senders' second tick).
                if (connectedUser != null) try { app.chat?.markAllDelivered() }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }
                unreadNotices = if (connectedUser == null) 0 else try {
                    app.notices?.list()?.count { !it.read } ?: 0
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { unreadNotices }
                // Sum of what is unattended in each conversation (messages and appointment changes).
                unreadChats = if (connectedUser == null) 0 else try {
                    app.chat?.conversations()?.sumOf { it.unreadCount } ?: 0
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { unreadChats }
            }
            val openFromPush by openNotices
            LaunchedEffect(openFromPush) {
                if (openFromPush) { nav = Navigation().open(Tab.NOTICES); openNotices.value = false }
            }
            // A push that leads to an appointment (#77) opens its conversation once the account is connected; if it
            // cannot be found the notices list stays open, where the same notice leads there too.
            val pushConversation by openFromPushConversation
            LaunchedEffect(pushConversation, connectedUser) {
                val (id, notice) = pushConversation ?: return@LaunchedEffect
                if (connectedUser == null) return@LaunchedEffect
                openFromPushConversation.value = null
                val call = callFromPush.value
                callFromPush.value = null
                notice?.let { app.applicationScope.launch {
                    try { app.notices?.markRead(listOf(it)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }
                } }
                // «Llamar» does not cancel the notification by itself (only tapping its body does).
                if (call != null) getSystemService(android.app.NotificationManager::class.java).cancel(notice, 0)
                es.teloarreglo.notices.openNoticeConversation(id, { app.chat?.conversations() }, { it.id }) {
                    nav = Navigation().openFromNotice(it)
                }
                // «Llamar» (#81): the number is read now; with it the dialer opens over the appointment, without it
                // the appointment stays open.
                if (call != null) {
                    val action = es.teloarreglo.notices.callNoticeAction(id, call) { c, a -> app.appointments?.contactPhone(c, a) }
                    if (action is es.teloarreglo.notices.CallNoticeAction.Dial) openDialUri(this@MainActivity, action.uri)
                }
            }
            LaunchedEffect(access.stage == AccessStage.CHECKING, connectedUser, returned) {
                if (access.stage != AccessStage.CHECKING) homeSession?.load(connectedUser)
            }
            // Person's name (#40): asked once, before the home step, when the server confirms it is missing.
            val nameSession = app.accountNameSession
            val nameStatus by (nameSession?.status ?: remember { kotlinx.coroutines.flow.MutableStateFlow(AccountNameStatus.Unknown) })
                .collectAsStateWithLifecycle()
            LaunchedEffect(access.stage == AccessStage.CHECKING, connectedUser, returned) {
                if (access.stage != AccessStage.CHECKING) nameSession?.load(connectedUser)
            }
            val mustGiveName = nameSession != null && connectedUser != null && nameStatus == AccountNameStatus.Missing &&
                access.account?.isAdministrator != true && !emailLinkPending
            val home = (homeStatus as? HomeStatus.Present)?.home
            // Search from home (#59): started as soon as the account and its home are known, during the splash.
            LaunchedEffect(access, home) { app.searchSession?.onAccess(access, home) }
            val mustGiveHome = homeSession != null && connectedUser != null && homeStatus == HomeStatus.Missing &&
                access.account?.isAdministrator != true && !emailLinkPending
            // Contact phone (#74): third mandatory step, after the name and the home, when the server confirms it is missing.
            val phoneSession = app.contactPhoneSession
            val phoneStatus by (phoneSession?.status ?: remember { kotlinx.coroutines.flow.MutableStateFlow(ContactPhoneStatus.Unknown) })
                .collectAsStateWithLifecycle()
            LaunchedEffect(access.stage == AccessStage.CHECKING, connectedUser, returned) {
                if (access.stage != AccessStage.CHECKING) phoneSession?.load(connectedUser)
            }
            val mustGivePhone = phoneSession != null && connectedUser != null && phoneStatus == ContactPhoneStatus.Missing &&
                access.account?.isAdministrator != true && !emailLinkPending
            val changeLanguage: (String) -> Unit = { tag ->
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
            }
            val mapAvailability = remember { deviceMapAvailability(this@MainActivity) }
            // Single search (ADR 0001): from the saved home, GPS or a concejo, by distance; placed from Ajustes (#61).
            val proximitySource = app.search?.let { search ->
                ProximitySource(search,
                    ensurePermission = { ensureLocationPermission() },
                    locate = { currentLocation(this@MainActivity) },
                    concejos = app.concejos, map = mapAvailability,
                    home = home, askIfAway = { homeSession?.askIfAway(it) == true },
                    onChangeHome = { nav = nav.editHome() })
            }
            val session = Session(
                connected = connectedUser != null && app.chat != null && app.notices != null,
                mustGiveName = mustGiveName, mustGiveHome = mustGiveHome, mustGivePhone = mustGivePhone,
                emailLinkPending = emailLinkPending,
                hasHome = home != null,
            )
            val screen = nav.screen(session)
            // Back from a tab goes Home; at Home it leaves the app. Mandatory steps keep the system default.
            val mandatory = screen == MainScreen.NAME_STEP || screen == MainScreen.HOME_STEP || screen == MainScreen.PHONE_STEP
            BackHandler(enabled = !mandatory && nav.back() != null) { nav.back()?.let { nav = it } }
            // The screen expanding from the Avelino logo (#112), drawn over everything until Avelino is open.
            var avelinoReveal by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
            val animationsOn = rememberAnimationsOn()
            Box {
                Scaffold(
                    // Each screen handles the system insets itself; the scaffold only reserves the bar.
                    contentWindowInsets = WindowInsets(0),
                    bottomBar = {
                        if (screen.showsBar) MainBottomBar(nav.tab,
                            unreadNotices = unreadNotices, unreadChats = unreadChats, onSelect = { nav = nav.open(it) })
                    },
                ) { padding ->
                    Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
                        when (screen) {
                            MainScreen.NAME_STEP -> key(connectedUser) {
                                AccountNameScreen(nameSession!!, app.applicationScope,
                                    onSignOut = { app.applicationScope.launch { app.identity.signOut() } })
                            }
                            MainScreen.PHONE_STEP -> key(connectedUser) {
                                ContactPhoneScreen(phoneSession!!, app.applicationScope,
                                    onSignOut = { app.applicationScope.launch { app.identity.signOut() } })
                            }
                            MainScreen.HOME_STEP, MainScreen.HOME_EDITOR -> key(connectedUser) {
                                HomeAddressScreen(homeSession!!, app.addressAutocomplete,
                                    PinSource({ ensureLocationPermission() }, { currentLocation(this@MainActivity) },
                                        mapsReady = deviceMapAvailability(this@MainActivity) == es.teloarreglo.search.MapAvailability.READY),
                                    app.applicationScope, required = mustGiveHome,
                                    onDone = { nav = nav.doneEditingHome() },
                                    onSignOut = { nav = nav.doneEditingHome(); app.applicationScope.launch { app.identity.signOut() } })
                            }
                            MainScreen.PROFILE_EDITOR -> app.professionalProfiles?.let { profiles ->
                                ProfileEditorScreen(profiles, app.concejos, app.applicationScope,
                                    onBack = { nav = nav.back() ?: Navigation() },
                                    onStarted = { app.identity.restore() }, covers = app.covers, agenda = app.agenda,
                                    zones = app.workZones)
                            }
                            MainScreen.NOTICES -> key(connectedUser) {
                                NoticesScreen(app.notices!!, app.push, connectedUser!!, app.applicationScope,
                                    askPermission = { ensureNotificationPermission() },
                                    onOpenConversation = { id ->
                                        es.teloarreglo.notices.openNoticeConversation(id, { app.chat?.conversations() }, { it.id }) {
                                            nav = Navigation().openFromNotice(it)
                                        }
                                    },
                                    onOpenAccount = { nav = nav.open(Tab.ACCOUNT) },
                                    onBack = { nav = Navigation() })
                            }
                            MainScreen.CHATS, MainScreen.CONVERSATION -> key(connectedUser) {
                                ChatRoute(app.chat!!, connectedUser!!, nav.contactProfile, nav.conversation,
                                    onOpened = { nav = nav.openConversation(it) },
                                    onBack = { nav = nav.back() ?: Navigation() },
                                    appointmentsSlot = app.appointments?.let { appointments -> { conversation ->
                                        AppointmentsPanel(appointments, connectedUser, conversation, app.applicationScope,
                                            PinSource({ ensureLocationPermission() }, { currentLocation(this@MainActivity) },
                                                mapsReady = deviceMapAvailability(this@MainActivity) == es.teloarreglo.search.MapAvailability.READY,
                                                home = home),
                                            incidentTools = app.incidents?.let { IncidentTools(it, app.chatAttachments, app.warrantyClaims) },
                                            reviews = app.reviews, zones = app.workZones, arrivals = app.arrivals,
                                            assistant = app.assistant, visitConfirmations = app.visitConfirmations,
                                            bannerPulse = app.bannerPulse)
                                    } },
                                    attachments = app.chatAttachments,
                                    evidence = app.incidents?.let { remember(it) { ChatEvidenceLink(it, app.applicationScope) } },
                                    onBrowse = { nav = nav.open(Tab.HOME) }, assistant = app.assistant)
                            }
                            MainScreen.ACCESS, MainScreen.EMAIL_LINK -> AccessScreen(app.identity, changeLanguage,
                                onLeaveLink = {
                                    // Clears the invalid-link error so the catalogue can be reached.
                                    app.identity.dismiss()
                                    nav = Navigation()
                                },
                                onProfile = { nav = nav.showProfile(it) },
                                operationScope = app.applicationScope,
                                googleAuth = app.googleAuth, profileReviews = app.profileReviews,
                                subscriptions = app.subscriptions, statistics = app.statistics, agenda = app.agenda,
                                nameSlot = nameSession?.let { session -> { AccountNameCard(session, app.applicationScope) } },
                                phoneSlot = phoneSession?.let { session -> { ContactPhoneCard(session, app.applicationScope) } },
                                homeSlot = homeSession?.let { session -> { HomeSummaryCard(session, onChange = { nav = nav.editHome() }) } },
                                searchSlot = proximitySource?.let { source -> {
                                    val proximity = rememberProximity(source, app.catalogue, app.searchSession?.trade?.value, app.searchSession)
                                    if (proximity != null) SearchSettings(proximity, app.searchPreferences.showMap, app.searchPreferences::showMap)
                                } },
                                onEditProfile = app.professionalProfiles?.let { { nav = nav.editProfile() } })
                            MainScreen.AVELINO -> key(connectedUser) {
                                AvelinoRoute(app.avelino!!, connectedUser!!,
                                    onBack = { nav = nav.back() ?: Navigation() },
                                    onOpenSearch = { trade -> app.searchSession?.trade?.value = trade; nav = nav.open(Tab.HOME) },
                                    onSetHome = { nav = nav.editHome() },
                                    links = AvelinoLinks(app.catalogue, home,
                                        onOpenProfile = { nav = nav.showProfileFromAvelino(it) },
                                        onOpenConversation = { nav = nav.openConversation(it) }),
                                    channels = app.chat?.let { chat -> app.appointments?.let { appointments -> app.chatAttachments?.let { attachments ->
                                        { cached: (String) -> ByteArray? ->
                                            es.teloarreglo.avelino.ChannelsOf(chat, appointments, attachments, app.avelino!!, cached) }
                                    } } })
                            }
                            MainScreen.CATALOGUE -> CatalogueScreen(app.catalogue,
                                initialProfileId = nav.profile, covers = app.covers, ownedProfileId = owner,
                                onContact = { nav = nav.showProfile(it).contact(it) },
                                // Opened from another tab (Cuenta): closing the profile returns there.
                                onCloseProfile = if (nav.returnTo != null || nav.avelino) { { nav = nav.back() ?: Navigation() } } else null,
                                reviews = app.reviews, searchSession = app.searchSession,
                                showMap = app.searchPreferences.showMap,
                                proximitySource = proximitySource,
                                avelinoAction = app.avelino?.let { {
                                    val entry = avelinoEntry(session)
                                    AvelinoEntryButton(entry) { origin ->
                                        // Only the Consulta opens with the expansion; signing in or the home go straight there.
                                        if (entry == AvelinoEntry.READY && animationsOn) avelinoReveal = origin
                                        else nav = nav.talkToAvelino(session)
                                    }
                                } })
                        }
                    }
                }
                avelinoReveal?.let { origin ->
                    AvelinoReveal(origin, onCovered = { nav = nav.talkToAvelino(session) }, onFinished = { avelinoReveal = null })
                }
            }
        } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAuthLink(intent)
        readPushTarget(intent)
    }

    override fun onStart() {
        super.onStart()
        app.applicationScope.launch {
            app.identity.restore()
            returns.intValue++
            // Kept arrival choices follow the server: a start brought forward by an accepted change moves the alarm (#72).
            if (app.identity.state.value.stage == AccessStage.CONNECTED) es.teloarreglo.arrival.ArrivalSharing.sync(this@MainActivity)
            // A home check that failed for lack of network is retried when the app comes back.
            app.homeSession?.takeIf { it.status.value == HomeStatus.Failed }
                ?.load(app.identity.state.value.account?.userId)
            app.accountNameSession?.takeIf { it.status.value == AccountNameStatus.Failed }
                ?.load(app.identity.state.value.account?.userId)
            app.contactPhoneSession?.takeIf { it.status.value == ContactPhoneStatus.Failed }
                ?.load(app.identity.state.value.account?.userId)
        }
    }

    private fun handleAuthLink(intent: Intent?) {
        val link = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString ?: return
        // Same scope as restore(): the exchange must not be cancelled by navigation.
        app.applicationScope.launch { app.identity.handleAuthLink(link) }
    }
}
