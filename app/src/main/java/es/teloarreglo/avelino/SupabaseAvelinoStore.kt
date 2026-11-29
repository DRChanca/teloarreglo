package es.teloarreglo.avelino

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import kotlinx.coroutines.CancellationException
import java.io.IOException
import kotlin.time.Duration.Companion.minutes

/** RPCs of the Consulta (#105) and the private bucket `avelino-photos`, with the client's Supabase session. */
class SupabaseAvelinoStore(private val client: SupabaseClient) : AvelinoStore {
    private val bucket get() = client.storage.from("avelino-photos")

    override suspend fun userId(): String? = client.auth.currentUserOrNull()?.id

    override suspend fun rpc(name: String): String = mapped { client.postgrest.rpc(name).data }

    override suspend fun upload(path: String, bytes: ByteArray, contentType: String) {
        try {
            mapped { bucket.upload(path, bytes) { this.contentType = ContentType.parse(contentType); upsert = false } }
        } catch (e: AvelinoException) {
            // A lost response after a stored upload: the same path is already there, as in the chat's attachments.
            val text = ((e.cause as? RestException)?.let { it.error + " " + it.description.orEmpty() } ?: "").lowercase()
            if ("already exists" !in text && "duplicate" !in text) throw e
        }
    }

    override suspend fun signedUrl(path: String): String = mapped { bucket.createSignedUrl(path, 10.minutes) }

    private inline fun <T> mapped(block: () -> T): T = try { block() } catch (e: CancellationException) { throw e }
        catch (e: RestException) {
            throw AvelinoException(if (e.statusCode == 401 || e.statusCode == 403) AvelinoFailure.ACCESS else AvelinoFailure.SERVICE, e)
        } catch (e: HttpRequestException) { throw AvelinoException(AvelinoFailure.NETWORK, e) }
        catch (e: IOException) { throw AvelinoException(AvelinoFailure.NETWORK, e) }
}
