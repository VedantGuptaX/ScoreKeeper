package com.dev.scorekeeper.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Invite-only ("experimental") features. A feature is switched on for one account by an admin, who adds its name
 * to that account's Supabase app metadata under [METADATA_KEY], for example `["demo_mode"]`.
 * App metadata can only be written with admin rights (SQL or the service role), never by the signed-in user.
 * Guests have no account, so they never get an experimental feature.
 */
object ExperimentalAccess {
    const val DEMO_MODE = "demo_mode"
    const val METADATA_KEY = "experimental_features"

    /** Feature names found in an account's app metadata: trimmed, lower-case, text entries only. */
    fun parse(appMetadata: JsonObject?): Set<String> =
        (appMetadata?.get(METADATA_KEY) as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim()?.lowercase()?.takeIf(String::isNotEmpty) }
            ?.toSet().orEmpty()

    /** Demo mode is offered to granted accounts, and to builds made with DEMO_MODE_DEFAULT=true (developer builds). */
    fun demoAvailable(features: Set<String>, developerBuild: Boolean): Boolean = developerBuild || DEMO_MODE in features

    /** The text rules the server enforces on a request (reason 3 to 100 characters, description 10 to 1000). */
    fun requestValid(reason: String, description: String): Boolean =
        reason.trim().length in 3..100 && description.trim().length in 10..1000

    /** Demo mode is on only if it was chosen AND is still available, so losing access switches it off. */
    fun demoActive(chosen: Boolean, available: Boolean): Boolean = chosen && available
}
