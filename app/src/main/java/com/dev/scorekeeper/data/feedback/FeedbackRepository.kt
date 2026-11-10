package com.dev.scorekeeper.data.feedback

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/** Sends "Give us feedback" submissions (email, 1-10 rating, message) to Supabase. Works without an account. */
@Singleton
class FeedbackRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val supabase: SupabaseClient
) {
    suspend fun submit(email: String, rating: Int, message: String) {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        supabase.postgrest.rpc("submit_feedback", buildJsonObject {
            put("p_email", email.trim())
            put("p_rating", rating)
            put("p_message", message.trim())
            put("p_app_version", version)
        })
    }
}
