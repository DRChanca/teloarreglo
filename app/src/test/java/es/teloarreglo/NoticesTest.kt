package es.teloarreglo

import es.teloarreglo.notices.Notice
import es.teloarreglo.notices.NoticeDestination
import es.teloarreglo.notices.NoticeOpening
import es.teloarreglo.notices.openNoticeConversation
import es.teloarreglo.notices.NoticeTopic
import es.teloarreglo.notices.destination
import es.teloarreglo.notices.pushDestination
import es.teloarreglo.notices.readOnSight
import kotlinx.serialization.json.jsonObject
import es.teloarreglo.notices.PushDevices
import es.teloarreglo.notices.PushPreferences
import es.teloarreglo.notices.PushRegistration
import es.teloarreglo.notices.PushStatus
import es.teloarreglo.notices.PushTokenSource
import es.teloarreglo.notices.SupabaseNotices
import es.teloarreglo.notices.topic
import es.teloarreglo.notices.WarrantyResolution
import es.teloarreglo.notices.pushWarrantyResolution
import es.teloarreglo.notices.warrantyResolution
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.logging.LogLevel
import io.github.jan.supabase.postgrest.Postgrest
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class NoticesTest {
    private val requests = mutableListOf<Pair<String, String>>()
    private fun client(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        createSupabaseClient("https://notices.example.org", "public-key") {
            defaultLogLevel = LogLevel.NONE
            install(Postgrest)
            httpEngine = MockEngine { request ->
                requests += request.url.encodedPath to ((request.body as? io.ktor.http.content.TextContent)?.text ?: "")
                respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }

    @Test fun theAccountReadsItsPersistedNoticesWithReadStateAndTarget() = runTest {
        val client = client("""[
            {"id":"n1","kind":"message","payload":{"conversation_id":"c1"},"created_at":"2026-11-23T10:00:00+00:00","read":false,"count":3},
            {"id":"n2","kind":"appointment","payload":{"conversation_id":"c1","appointment_id":"a1","event":"done"},"created_at":"2026-11-23T09:00:00+00:00","read":true,"count":1},
            {"id":"n3","kind":"profile_review","payload":{"status":"rejected","reason":"Falta"},"created_at":"2026-11-22T09:00:00+00:00","read":false,"count":1}]""")
        try {
            val notices = SupabaseNotices(client).list()
            assertEquals("/rest/v1/rpc/my_notices", requests.single().first)
            assertEquals(listOf("n1", "n2", "n3"), notices.map { it.id })
            assertEquals(3, notices[0].count)
            assertFalse(notices[0].read)
            assertEquals("c1", notices[1].conversationId)
            assertEquals(NoticeTopic.DONE, notices[1].topic())
            assertEquals(NoticeTopic.PROFILE_REJECTED, notices[2].topic())
            assertNull(notices[2].conversationId)
        } finally { client.close() }
    }

    @Test fun markingReadSendsOnlyTheChosenIds() = runTest {
        val client = client("null")
        try {
            SupabaseNotices(client).markRead(listOf("n1", "n2"))
            assertEquals("/rest/v1/rpc/mark_notices_read", requests.single().first)
            assertEquals("""{"p_ids":["n1","n2"]}""", requests.single().second)
        } finally { client.close() }
    }

    @Test fun everyKnownEventHasItsOwnTopicAndNewOnesFallBackToAGenericOne() {
        fun t(kind: String, event: String?) = es.teloarreglo.notices.Notice("i", kind, kotlinx.serialization.json.buildJsonObject {
            if (event != null) put(if (kind == "profile_review") "status" else "event", kotlinx.serialization.json.JsonPrimitive(event))
        }, "2026-11-23T10:00:00Z").topic()
        assertEquals(NoticeTopic.MESSAGE, t("message", null))
        assertEquals(NoticeTopic.REQUEST, t("appointment", "requested"))
        assertEquals(NoticeTopic.PROPOSAL, t("appointment", "proposed"))
        assertEquals(NoticeTopic.REJECTED, t("appointment", "rejected"))
        assertEquals(NoticeTopic.CONFIRMED, t("appointment", "accepted"))
        assertEquals(NoticeTopic.CHANGE, t("appointment", "change_proposed"))
        assertEquals(NoticeTopic.CHANGE, t("appointment", "address_correction_requested"))
        assertEquals(NoticeTopic.CHANGE_DECIDED, t("appointment", "change_accepted"))
        assertEquals(NoticeTopic.CHANGE_DECIDED, t("appointment", "change_rejected"))
        assertEquals(NoticeTopic.STARTED, t("appointment", "started"))
        assertEquals(NoticeTopic.CANCELLED, t("appointment", "cancelled"))
        assertEquals(NoticeTopic.DONE, t("appointment", "done"))
        assertEquals(NoticeTopic.REMINDER, t("appointment", "reminder"))
        assertEquals(NoticeTopic.COMPLETED, t("appointment", "completed"))
        assertEquals(NoticeTopic.INCIDENT, t("appointment", "incident_reported"))
        assertEquals(NoticeTopic.REVIEW, t("appointment", "review_published"))
        assertEquals(NoticeTopic.WARRANTY, t("appointment", "warranty_resolved"))
        assertEquals(NoticeTopic.PROFESSIONAL_NEAR, t("appointment", "professional_near"))
        assertEquals(NoticeTopic.APPOINTMENT_OTHER, t("appointment", "something_new"))
        assertEquals(NoticeTopic.PROFILE_APPROVED, t("profile_review", "approved"))
        assertEquals(NoticeTopic.OTHER, t("future_kind", null))
    }

    @Test fun theProximityNoticeSaysTheProfessionalIsNearInEveryLanguageAndOpensTheConversation() {
        val notice = Notice("n", "appointment", kotlinx.serialization.json.Json.parseToJsonElement(
            """{"appointment_id":"a1","conversation_id":"c1","event":"professional_near"}""").jsonObject, "2026-11-25T10:00:00Z")
        assertEquals(NoticeTopic.PROFESSIONAL_NEAR, notice.topic())
        assertEquals(NoticeDestination.Conversation("c1"), notice.destination())
        val texts = mapOf("values" to "Tu profesional está cerca", "values-en" to "Your professional is nearby",
            "values-fr" to "Votre professionnel est tout près", "values-de" to "Deine Fachkraft ist in der Nähe")
        texts.forEach { (folder, text) ->
            val xml = java.io.File("src/main/res/$folder/strings.xml").readText()
            assertTrue("$folder: $text", xml.contains("""<string name="notices_topic_professional_near">$text</string>"""))
        }
    }

    @Test fun theWarrantyResolutionSaysTheAmountAndTheReasonInTheNoticeAndThePushInEveryLanguage() {
        val notice = notice("w", "appointment",
            """{"appointment_id":"a1","conversation_id":"c1","event":"warranty_resolved","amount_cents":8500,"reason":"Trabajo defectuoso"}""")
        assertEquals(WarrantyResolution(8500, "Trabajo defectuoso"), notice.warrantyResolution())
        assertEquals(WarrantyResolution(0, "Sin defecto"), pushWarrantyResolution(mapOf("kind" to "appointment",
            "event" to "warranty_resolved", "amount_cents" to "0", "reason" to "Sin defecto")))
        assertNull(notice("d", "appointment", """{"event":"done","conversation_id":"c1"}""").warrantyResolution())
        assertNull(pushWarrantyResolution(mapOf("kind" to "appointment", "event" to "done")))
        val texts = mapOf("values" to "Importe: %1\$s. Motivo: %2\$s", "values-en" to "Amount: %1\$s. Reason: %2\$s",
            "values-fr" to "Montant : %1\$s. Motif : %2\$s", "values-de" to "Betrag: %1\$s. Grund: %2\$s")
        texts.forEach { (folder, text) ->
            val xml = java.io.File("src/main/res/$folder/strings.xml").readText()
            assertTrue("$folder: $text", xml.contains("""<string name="notices_warranty_resolution">$text</string>"""))
        }
    }

    private class FakeDevices : PushDevices {
        val calls = mutableListOf<String>()
        var fail = false
        override suspend fun register(installationId: String, token: String, enabled: Boolean) {
            if (fail) error("offline")
            calls += "register $installationId $token $enabled"
        }
        override suspend fun unregister(installationId: String) {
            if (fail) error("offline")
            calls += "unregister $installationId"
        }
    }
    private class FakeTokens(override val available: Boolean = true, var value: String? = "fcm-1") : PushTokenSource {
        override suspend fun token() = value
    }
    private class MemoryPreferences : PushPreferences {
        override val installationId = "install-1"
        override var enabled = true
        override var signedInUser: String? = null
    }

    @Test fun aSignedInAccountRegistersThisDeviceAndOnlyItsPushesAreShown() = runTest {
        val devices = FakeDevices(); val prefs = MemoryPreferences()
        val push = PushRegistration(devices, FakeTokens(), prefs) { true }
        push.sync("user-a")
        assertEquals(listOf("register install-1 fcm-1 true"), devices.calls)
        assertEquals(PushStatus.ACTIVE, push.status.value)
        assertTrue(push.accepts("user-a"))
        assertFalse(push.accepts("user-b"))
    }

    @Test fun withoutAndroidPermissionTheDeviceIsRegisteredButNotPushed() = runTest {
        val devices = FakeDevices()
        val push = PushRegistration(devices, FakeTokens(), MemoryPreferences()) { false }
        push.sync("user-a")
        assertEquals(listOf("register install-1 fcm-1 false"), devices.calls)
        assertEquals(PushStatus.PERMISSION_NEEDED, push.status.value)
    }

    @Test fun turningNotificationsOffIsRememberedAndSentToTheServer() = runTest {
        val devices = FakeDevices(); val prefs = MemoryPreferences()
        val push = PushRegistration(devices, FakeTokens(), prefs) { true }
        push.sync("user-a")
        push.setEnabled(false)
        assertFalse(prefs.enabled)
        assertEquals("register install-1 fcm-1 false", devices.calls.last())
        assertEquals(PushStatus.OFF, push.status.value)
    }

    @Test fun signingOutUnregistersFirstAndStopsShowingThatAccountsPushesEvenOffline() = runTest {
        val devices = FakeDevices(); val prefs = MemoryPreferences()
        val push = PushRegistration(devices, FakeTokens(), prefs) { true }
        push.sync("user-a")
        devices.fail = true
        push.beforeSignOut()
        assertNull(prefs.signedInUser)
        assertFalse(push.accepts("user-a"))
        devices.fail = false
        push.beforeSignOut()
        assertEquals("unregister install-1", devices.calls.last())
    }

    // 30-11-2026: the permission was granted with the app open (no return to the foreground), the server kept this
    // device as «no push» and «Tu profesional está cerca» was never sent to it.
    @Test fun aPermissionGrantedWithTheAppOpenIsToldToTheServer() = runTest {
        val devices = FakeDevices()
        var granted = false
        val push = PushRegistration(devices, FakeTokens(), MemoryPreferences()) { granted }
        push.sync("user-a")
        push.followPermission()
        assertEquals(listOf("register install-1 fcm-1 false"), devices.calls)
        granted = true
        push.followPermission()
        assertEquals("register install-1 fcm-1 true", devices.calls.last())
        assertEquals(PushStatus.ACTIVE, push.status.value)
        // Nothing changed since: the server is not asked again.
        push.followPermission()
        assertEquals(2, devices.calls.size)
        granted = false
        push.followPermission()
        assertEquals("register install-1 fcm-1 false", devices.calls.last())
        assertEquals(PushStatus.PERMISSION_NEEDED, push.status.value)
    }

    @Test fun followingThePermissionRetriesARegistrationThatFailedAndDoesNothingSignedOut() = runTest {
        val devices = FakeDevices().apply { fail = true }
        val push = PushRegistration(devices, FakeTokens(), MemoryPreferences()) { true }
        push.followPermission()
        assertEquals(PushStatus.SIGNED_OUT, push.status.value)
        push.sync("user-a")
        assertEquals(PushStatus.FAILED, push.status.value)
        devices.fail = false
        push.followPermission()
        assertEquals(listOf("register install-1 fcm-1 true"), devices.calls)
        assertEquals(PushStatus.ACTIVE, push.status.value)
        push.beforeSignOut()
        push.followPermission()
        assertEquals("unregister install-1", devices.calls.last())
    }

    @Test fun withoutFirebaseConfigurationNoticesStayInTheAppOnly() = runTest {
        val devices = FakeDevices()
        val push = PushRegistration(devices, FakeTokens(available = false), MemoryPreferences()) { true }
        push.sync("user-a")
        assertEquals(emptyList<String>(), devices.calls)
        assertEquals(PushStatus.NOT_CONFIGURED, push.status.value)
    }

    @Test fun aRegistrationFailureIsShownAndDoesNotThrow() = runTest {
        val devices = FakeDevices().apply { fail = true }
        val push = PushRegistration(devices, FakeTokens(), MemoryPreferences()) { true }
        push.sync("user-a")
        assertEquals(PushStatus.FAILED, push.status.value)
    }

    private fun notice(id: String, kind: String, payload: String, read: Boolean = false) = Notice(
        id, kind, kotlinx.serialization.json.Json.parseToJsonElement(payload).jsonObject, "2026-11-23T10:00:00+00:00", read)

    @Test fun eachNoticeSaysWhereItLeads() {
        assertEquals(NoticeDestination.Conversation("c1"), notice("n1", "message", """{"conversation_id":"c1"}""").destination())
        assertEquals(NoticeDestination.Conversation("c1"),
            notice("n2", "appointment", """{"conversation_id":"c1","event":"done"}""").destination())
        assertEquals(NoticeDestination.Account, notice("n3", "profile_review", """{"status":"approved"}""").destination())
        assertNull(notice("n4", "appointment", """{"event":"reminder"}""").destination())
    }

    @Test fun theCallNoticeHasItsOwnTopicAndOpensItsAppointment() {
        val call = notice("n5", "call_client", """{"appointment_id":"a1","conversation_id":"c1"}""")
        assertEquals(NoticeTopic.CALL_CLIENT, call.topic())
        assertEquals(NoticeTopic.CALL_CLIENT, es.teloarreglo.notices.topicOf("call_client", ""))
        // The appointment is shown in its conversation: that is where tapping the notice leads.
        assertEquals(NoticeDestination.Conversation("c1"), call.destination())
    }

    @Test fun tappingACallPushOpensItsAppointmentWhileOtherPushesOpenTheNotices() {
        val open = ::pushDestination
        assertEquals(NoticeDestination.Conversation("c1"),
            open(mapOf("kind" to "call_client", "event" to "", "appointment_id" to "a1", "conversation_id" to "c1")))
        assertNull(open(mapOf("kind" to "call_client", "event" to "", "appointment_id" to "a1", "conversation_id" to "")))
        assertNull(open(mapOf("kind" to "appointment", "event" to "done", "conversation_id" to "c1")))
        assertNull(open(mapOf("kind" to "message", "conversation_id" to "c1")))
    }

    @Test fun unreadNoticesWithoutDestinationAreReadOnSight() {
        val list = listOf(
            notice("n1", "message", """{"conversation_id":"c1"}"""),
            notice("n2", "appointment", """{"event":"reminder"}"""),
            notice("n3", "other", """{}""", read = true),
            notice("n4", "profile_review", """{"status":"rejected"}"""),
            notice("n5", "other", """{}"""),
        )
        assertEquals(listOf("n2", "n5"), list.readOnSight())
    }

    @Test fun openingANoticesConversationTellsAMissingOneFromAnUnreachableService() = runTest {
        val opened = mutableListOf<String>()
        assertEquals(NoticeOpening.OPENED, openNoticeConversation("c1", { listOf("c0", "c1") }, { it }) { opened += it })
        assertEquals(listOf("c1"), opened)
        assertEquals(NoticeOpening.NOT_FOUND, openNoticeConversation("c9", { listOf("c0", "c1") }, { it }) { opened += it })
        assertEquals(NoticeOpening.UNREACHABLE,
            openNoticeConversation<String>("c1", { throw java.io.IOException("offline") }, { it }) { opened += it })
        assertEquals(NoticeOpening.UNREACHABLE, openNoticeConversation<String>("c1", { null }, { it }) { opened += it })
        assertEquals(listOf("c1"), opened)
    }
}
