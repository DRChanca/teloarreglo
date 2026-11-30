package es.teloarreglo

import android.app.Application
import es.teloarreglo.identity.AccessError
import es.teloarreglo.identity.AccessStage
import es.teloarreglo.identity.AccessState
import es.teloarreglo.identity.EncryptedSessionManager
import es.teloarreglo.identity.Identity
import es.teloarreglo.identity.SupabaseIdentity
import es.teloarreglo.catalogue.Catalogue
import es.teloarreglo.catalogue.PublicProfile
import es.teloarreglo.catalogue.SupabaseCatalogue
import es.teloarreglo.catalogue.ProfessionalCovers
import es.teloarreglo.catalogue.SupabaseProfessionalCovers
import es.teloarreglo.appointments.Appointments
import es.teloarreglo.appointments.SupabaseAppointments
import es.teloarreglo.catalogue.ProfileReviews
import es.teloarreglo.catalogue.SupabaseProfileReviews
import es.teloarreglo.chat.Chat
import es.teloarreglo.chat.ChatAttachments
import es.teloarreglo.chat.SupabaseChatAttachments
import es.teloarreglo.chat.SupabaseChat
import es.teloarreglo.search.HttpProfessionalSearch
import es.teloarreglo.search.ProfessionalSearch
import es.teloarreglo.search.ConcejoDirectory
import es.teloarreglo.search.SupabaseConcejoDirectory
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.FlowType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.compose.auth.ComposeAuth
import io.github.jan.supabase.compose.auth.composeAuth
import io.github.jan.supabase.compose.auth.googleNativeLogin
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.storage.Storage
import io.github.jan.supabase.storage.resumable.MemoryResumableCache
import io.github.jan.supabase.logging.LogLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.time.Duration.Companion.seconds

/** Host of the links that return from verification and recovery emails. */
const val AUTH_LINK_HOST = "auth"

class TeloarregloApplication : Application() {
    internal val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        // Firebase must exist before FCM wakes the messaging service with the app closed.
        firebaseTokens
    }

    /** Each variant has its own scheme so both APKs can be installed side by side. */
    val authLink = "${BuildConfig.APPLICATION_ID}://$AUTH_LINK_HOST"

    private val client: SupabaseClient? by lazy {
        if (!BuildConfig.SUPABASE_URL.startsWith("https://") ||
            !BuildConfig.SUPABASE_KEY.startsWith("sb_publishable_")
        ) {
            null
        } else {
            createSupabaseClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY) {
                defaultLogLevel = LogLevel.NONE
                install(Auth) {
                    autoLoadFromStorage = false
                    // The session stays in memory with the app in the background. With these callbacks the SDK drops
                    // it there, and what runs without a screen (the arrival sharing service, a push that marks a
                    // message delivered) went out with the public key alone and was refused (30-11-2026).
                    enableLifecycleCallbacks = false
                    sessionManager = EncryptedSessionManager(this@TeloarregloApplication)
                    // Email links carry a one-time code that only this device can exchange.
                    flowType = FlowType.PKCE
                    scheme = BuildConfig.APPLICATION_ID
                    host = AUTH_LINK_HOST
                }
                install(Postgrest)
                install(Storage) { resumable { cache = MemoryResumableCache() } }
                if (BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotEmpty()) {
                    install(ComposeAuth) { googleNativeLogin(serverClientId = BuildConfig.GOOGLE_WEB_CLIENT_ID) }
                }
                requestTimeout = 15.seconds
            }
        }
    }

    val identity: Identity by lazy {
        client?.let { c ->
            SignOutAwareIdentity(SupabaseIdentity(c, applicationScope, authLink)) {
                // While the session still works: the arrival sharing of this phone stops (#72), then push leaves.
                es.teloarreglo.arrival.ArrivalSharing.stopAll(this)
                push?.beforeSignOut()
            }
        } ?: MissingConfiguration()
    }

    /** Persisted notices of the signed-in account (#32); null without configuration. */
    val notices: es.teloarreglo.notices.Notices? by lazy { client?.let { es.teloarreglo.notices.SupabaseNotices(it) } }
    private val firebaseTokens by lazy { es.teloarreglo.notices.FirebasePushTokens(this) }
    val pushPreferences by lazy { es.teloarreglo.notices.SharedPushPreferences(this) }
    /** Push registration of this installation (#32); without Firebase configuration it reports NOT_CONFIGURED. */
    val push: es.teloarreglo.notices.PushRegistration? by lazy {
        client?.let {
            es.teloarreglo.notices.PushRegistration(es.teloarreglo.notices.SupabaseNotices(it),
                firebaseTokens, pushPreferences) {
                es.teloarreglo.notices.notificationPermissionGranted(this)
            }
        }
    }
    val catalogue: Catalogue by lazy { client?.let(::SupabaseCatalogue) ?: MissingCatalogueConfiguration() }
    val covers: ProfessionalCovers? by lazy { client?.let(::SupabaseProfessionalCovers) }
    val chat: Chat? by lazy { client?.let(::SupabaseChat) }
    val appointments: Appointments? by lazy { client?.let(::SupabaseAppointments) }
    /** Incidents and private evidence of appointments (#26). */
    val incidents: es.teloarreglo.appointments.Incidents? by lazy { client?.let { es.teloarreglo.appointments.SupabaseIncidents(it) } }
    val warrantyClaims: es.teloarreglo.appointments.WarrantyClaims? by lazy {
        client?.let { es.teloarreglo.appointments.SupabaseWarrantyClaims(it) }
    }
    /** Reviews of performed appointments and the public ones of a profile (#28). */
    val reviews: es.teloarreglo.appointments.Reviews? by lazy { client?.let { es.teloarreglo.appointments.SupabaseReviews(it) } }
    /** The professional's single agenda (#21); confirmations reserve through it on the server. */
    val agenda: es.teloarreglo.appointments.Agenda? by lazy { client?.let { es.teloarreglo.appointments.SupabaseAgenda(it) } }
    /** The professional's choice to share their position in the ventana de llegada (#85), kept on this phone. */
    val arrivalChoices: es.teloarreglo.appointments.ArrivalChoices by lazy { es.teloarreglo.arrival.SharedArrivalChoices(this) }
    /** One round of «informar posición» (#85); null without configuration. */
    val arrivalRound: es.teloarreglo.appointments.ArrivalRound? by lazy {
        client?.let { c ->
            es.teloarreglo.appointments.ArrivalRound(es.teloarreglo.appointments.SupabaseArrivalPositions(c), arrivalChoices,
                // A round refused for lack of a session: the stored one is loaded and refreshed. Only a definitive
                // answer (expired or revoked: signed out) ends the sharing; without network the round tries again.
                restoreSession = {
                    identity.restore()
                    identity.state.value.stage != es.teloarreglo.identity.AccessStage.SIGNED_OUT
                }) {
                es.teloarreglo.arrival.arrivalFix(this)
            }
        }
    }
    val chatAttachments: ChatAttachments? by lazy { client?.let(::SupabaseChatAttachments) }
    /** Owner's profile review result decided in the private panel (#29). */
    val profileReviews: ProfileReviews? by lazy { client?.let(::SupabaseProfileReviews) }
    /** Owner presents and changes their professional profile for review (#30). */
    val professionalProfiles: es.teloarreglo.catalogue.ProfessionalProfiles? by lazy {
        client?.let { es.teloarreglo.catalogue.SupabaseProfessionalProfiles(it) }
    }
    /** Work zone notices and changes without review (ADR 0001). */
    val workZones: es.teloarreglo.catalogue.WorkZones? by lazy { client?.let { es.teloarreglo.catalogue.SupabaseWorkZones(it) } }
    /** «Leer llegada» for the client's confirmed appointment (#84, ADR 0002). */
    val arrivals: es.teloarreglo.appointments.Arrivals? by lazy { client?.let { es.teloarreglo.appointments.SupabaseArrivals(it) } }
    /** Simulated optional subscription (#33); never charges. */
    val subscriptions: es.teloarreglo.subscription.Subscriptions? by lazy { client?.let { es.teloarreglo.subscription.SupabaseSubscriptions(it) } }
    /** Ajustes › Estadísticas (#92): Estadísticas and Analíticas del negocio of the own profile. */
    val statistics: es.teloarreglo.statistics.StatisticsSource? by lazy { client?.let { es.teloarreglo.statistics.SupabaseStatistics(it) } }
    /** Asistente of Pro Asistente (#92): drafts through the Edge Function `assistant-draft`, never sent by itself. */
    val assistant: es.teloarreglo.assistant.Assistant? by lazy {
        client?.let { c ->
            es.teloarreglo.assistant.HttpAssistant(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY, HttpClient(OkHttp),
                token = { c.auth.currentAccessTokenOrNull() }, quotaReader = { es.teloarreglo.assistant.readAssistantQuota(c) })
        }
    }
    /** Avelino (#108): turns through the Edge Function `avelino`; the Consulta, quota and photos through Supabase. */
    val avelino: es.teloarreglo.avelino.Avelino? by lazy {
        client?.let { c ->
            // Up to 25 s per call to Claude on the server, plus the search: more than OkHttp's default 10 s.
            val http = HttpClient(OkHttp) { engine { config { readTimeout(45, java.util.concurrent.TimeUnit.SECONDS) } } }
            es.teloarreglo.avelino.HttpAvelino(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY, http,
                token = { c.auth.currentAccessTokenOrNull() }, store = es.teloarreglo.avelino.SupabaseAvelinoStore(c))
        }
    }
    /** Confirmación de visita (#92): the client's answer to «¿Estarás en casa?». */
    val visitConfirmations: es.teloarreglo.appointments.VisitConfirmations? by lazy {
        client?.let { es.teloarreglo.appointments.SupabaseVisitConfirmations(it) }
    }
    /** Nearby search through the public Edge Function; null without configuration. */
    val search: ProfessionalSearch? by lazy {
        client?.let { HttpProfessionalSearch(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY, HttpClient(OkHttp)) }
    }

    /** Concejos for the manual job location (#17); null without configuration. */
    val concejos: ConcejoDirectory? by lazy { client?.let(::SupabaseConcejoDirectory) }

    /** Private home address of the signed-in account (#37); null without configuration. */
    val homeSession: es.teloarreglo.home.HomeSession? by lazy {
        client?.let { es.teloarreglo.home.HomeSession(es.teloarreglo.home.SupabaseHomeAddresses(it)) }
    }

    /** The search of the app (#59), preloaded from home at start; null without configuration. */
    val searchSession: AppSearchSession? by lazy { search?.let { AppSearchSession(it, catalogue, applicationScope) } }

    /** Search options from Ajustes (#61), such as showing the map with the results. */
    val searchPreferences: SearchPreferences by lazy { SearchPreferences(getSharedPreferences("search", MODE_PRIVATE)) }
    /** What each account last saw of each conversation's appointments (#87): fingerprints only, on this phone. */
    val bannerPulse: es.teloarreglo.appointments.BannerPulse by lazy {
        es.teloarreglo.appointments.BannerPulse(
            es.teloarreglo.appointments.PreferencesSeenBanners(getSharedPreferences("seen_banners", MODE_PRIVATE)))
    }

    /** The person's own name (#40), asked once if the account has none; null without configuration. */
    val accountNameSession: es.teloarreglo.identity.AccountNameSession? by lazy {
        client?.let { es.teloarreglo.identity.AccountNameSession(es.teloarreglo.identity.SupabaseAccountNames(it)) }
    }

    /** Private contact phone (#74), asked after the name and the home if missing; null without configuration. */
    val contactPhoneSession: es.teloarreglo.identity.ContactPhoneSession? by lazy {
        client?.let { es.teloarreglo.identity.ContactPhoneSession(es.teloarreglo.identity.SupabaseContactPhones(it)) }
    }

    /** Google Places (New) autocomplete with the Maps key; null without key (pin/GPS fallback). */
    val addressAutocomplete: es.teloarreglo.home.AddressAutocomplete? by lazy {
        es.teloarreglo.home.GooglePlacesAutocomplete.create(this, BuildConfig.MAPS_API_KEY)
    }

    /** Native Google sign-in, only when its public web client ID is configured for this build. */
    val googleAuth: ComposeAuth?
        get() = client?.takeIf { BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotEmpty() }?.composeAuth
}

/** Unregisters this device for push before the session ends, so the next account never sees these pushes. */
/** Runs [beforeSignOut] (stop sharing the arrival, unregister push) while the session can still reach the server. */
private class SignOutAwareIdentity(private val inner: Identity, private val beforeSignOut: suspend () -> Unit) :
    Identity by inner {
    override suspend fun signOut() {
        beforeSignOut()
        inner.signOut()
    }
}

private class MissingCatalogueConfiguration : Catalogue {
    override suspend fun list(trade: String?): List<PublicProfile> = error("configuration_required")
    override suspend fun profile(id: String): PublicProfile? = error("configuration_required")
}

private class MissingConfiguration : Identity {
    override val state = MutableStateFlow(
        AccessState(AccessStage.SIGNED_OUT, error = AccessError.CONFIGURATION),
    )
    override suspend fun restore() = Unit
    override suspend fun signIn(email: String, password: String) = Unit
    override suspend fun signOut() = Unit
    override suspend fun signUp(email: String, password: String, name: String) = Unit
    override suspend fun resendVerification(email: String) = Unit
    override suspend fun requestPasswordReset(email: String) = Unit
    override suspend fun handleAuthLink(link: String) = false
    override suspend fun setNewPassword(password: String) = Unit
    override suspend fun completeGoogleSignIn() = Unit
    override fun reportGoogleFailure() = Unit
    override fun dismiss() = Unit
}
