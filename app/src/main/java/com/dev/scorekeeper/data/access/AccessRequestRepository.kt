package com.dev.scorekeeper.data.access

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/** A person's latest request for an invite-only feature. [status] is pending, approved, denied or revoked. */
@Serializable
data class AccessRequest(
    val status: String,
    val reason: String = "",
    @SerialName("admin_note") val adminNote: String? = null
)

/**
 * Asking for an invite-only feature. The request is saved by the server function `request_access`; the person can only
 * read their own requests. An admin answers in the Supabase dashboard (changing the request's status grants the feature).
 */
@Singleton
class AccessRequestRepository @Inject constructor(private val supabase: SupabaseClient) {

    /** The signed-in person's most recent request for [feature], or null if they never asked. */
    suspend fun latest(feature: String): AccessRequest? =
        supabase.from("access_requests").select(Columns.list("status", "reason", "admin_note")) {
            filter { eq("feature", feature) }
            order("created_at", Order.DESCENDING)
            limit(1)
        }.decodeList<AccessRequest>().firstOrNull()

    /** Sends a request. The server checks the text and refuses duplicates, with a message that is safe to show. */
    suspend fun request(feature: String, reason: String, description: String) {
        supabase.postgrest.rpc("request_access", buildJsonObject {
            put("p_feature", feature)
            put("p_reason", reason.trim())
            put("p_description", description.trim())
        })
    }
}
