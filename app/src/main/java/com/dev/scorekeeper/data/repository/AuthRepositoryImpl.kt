package com.dev.scorekeeper.data.repository

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.status.SessionStatus
import javax.inject.Inject
import javax.inject.Singleton

/** Thrown on login when the account exists but the email link hasn't been clicked yet. */
class EmailNotVerifiedException : Exception("Please verify your email to continue.")

/**
 * AuthRepository backed by Supabase Auth (email + password, email confirmation on).
 */
@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val supabase: SupabaseClient,
    private val settings: com.dev.scorekeeper.data.AppSettings
) : AuthRepository {

    private val auth get() = supabase.auth

    // Email awaiting verification; needed to resend the confirmation mail (no session exists yet).
    private var pendingEmail: String? = null

    override suspend fun signupReferee(email: String, password: String): Boolean {
        return try {
            auth.signUpWith(Email) {
                this.email = email.trim()
                this.password = password
            }
            pendingEmail = email.trim()
            true // With "Confirm email" on, Supabase sends the verification mail.
        } catch (e: Exception) {
            throw Exception(friendly(e, "Signup failed. Please try again."))
        }
    }

    override suspend fun loginReferee(email: String, password: String): Boolean {
        return try {
            auth.signInWith(Email) {
                this.email = email.trim()
                this.password = password
            }
            readGrant()      // the sign-in response already carries the account's app metadata
            true
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            if (msg.contains("not confirmed", ignoreCase = true)) {
                pendingEmail = email.trim()
                throw EmailNotVerifiedException()
            }
            throw Exception(friendly(e, "Login failed. Please try again."))
        }
    }

    override fun isRefereeLoggedIn(): Boolean = auth.currentSessionOrNull() != null

    override suspend fun logoutReferee() {
        runCatching { auth.signOut() }
        settings.setExperimentalFeatures(emptySet())   // a signed-out phone is a guest again: no experimental features
    }

    /** Takes the granted features from the current session's user (app metadata is server-side, users cannot edit it). */
    private fun readGrant() {
        settings.setExperimentalFeatures(com.dev.scorekeeper.data.ExperimentalAccess.parse(auth.currentUserOrNull()?.appMetadata))
    }

    override suspend fun refreshExperimentalAccess() {
        if (auth.currentSessionOrNull() == null) { settings.setExperimentalFeatures(emptySet()); return }
        // ask the server for the account as it is now, so a new or removed grant shows up; offline, keep what we had
        runCatching { auth.retrieveUserForCurrentSession(updateSession = true) }.onSuccess { readGrant() }
    }

    override fun currentUserEmail(): String? = auth.currentUserOrNull()?.email

    override fun currentUserId(): String? = auth.currentUserOrNull()?.id

    override suspend fun sendEmailVerification() {
        val email = pendingEmail ?: auth.currentUserOrNull()?.email
            ?: throw Exception("Enter your email and sign up or log in first.")
        try {
            auth.resendEmail(OtpType.Email.SIGNUP, email)
        } catch (e: Exception) {
            throw Exception(friendly(e, "Failed to send verification email."))
        }
    }

    override suspend fun reloadCurrentUser() {
        if (auth.currentSessionOrNull() == null) return
        try {
            auth.retrieveUserForCurrentSession(updateSession = true)
        } catch (e: Exception) {
            throw Exception(friendly(e, "Failed to refresh user status."))
        }
    }

    override suspend fun isCurrentUserEmailVerified(): Boolean {
        return try {
            reloadCurrentUser()
            auth.currentUserOrNull()?.emailConfirmedAt != null
        } catch (e: Exception) {
            false
        }
    }

    private fun friendly(e: Exception, fallback: String): String {
        val m = e.message.orEmpty()
        return when {
            m.contains("already registered", true) -> "This email address is already registered."
            m.contains("invalid login", true) || m.contains("invalid_credentials", true) ->
                "Invalid email or password."
            m.contains("password", true) && m.contains("least", true) ->
                "Password is too weak (min 6 characters)."
            m.contains("rate limit", true) -> "Too many attempts. Please wait a minute and retry."
            m.isNotBlank() -> m.lineSequence().first()
            else -> fallback
        }
    }
}
