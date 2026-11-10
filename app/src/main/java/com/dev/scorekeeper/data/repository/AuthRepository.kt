package com.dev.scorekeeper.data.repository

/**
 * Interface for the authentication repository.
 * Defines the contract for authentication operations, now including referee signup, login,
 * and email verification management.
 */
interface AuthRepository {
    /**
     * Attempts to register a new referee with the given email and password.
     *
     * @param email The new referee's email address.
     * @param password The new referee's password.
     * @return True if registration is successful, false otherwise.
     * @throws Exception if an error occurs during the registration process.
     */
    suspend fun signupReferee(email: String, password: String): Boolean

    /**
     * Attempts to log in a referee with the given email and password.
     *
     * @param email The referee's email address.
     * @param password The referee's password.
     * @return True if login is successful, false otherwise.
     * @throws Exception if an error occurs during the login process.
     */
    suspend fun loginReferee(email: String, password: String): Boolean

    /**
     * Checks if a referee is currently logged in.
     * @return True if a referee session exists, false otherwise.
     */
    fun isRefereeLoggedIn(): Boolean

    /**
     * Logs out the currently authenticated referee.
     */
    suspend fun logoutReferee()

    /**
     * Re-reads which invite-only features the signed-in account has been granted and passes them to the app settings.
     * Guests get none. With no connection the last known grant is kept.
     */
    suspend fun refreshExperimentalAccess()

    /** Email of the signed-in referee, or null for guests. */
    fun currentUserEmail(): String?

    /** Id of the signed-in referee, or null for guests. */
    fun currentUserId(): String?

    /**
     * Sends an email verification link to the current user.
     * @throws Exception if sending fails or no user is logged in.
     */
    suspend fun sendEmailVerification()

    /**
     * Reloads the current user's authentication state from Firebase.
     * This is useful to refresh the isEmailVerified property without re-logging in.
     * @throws Exception if reloading fails or no user is logged in.
     */
    suspend fun reloadCurrentUser()

    /**
     * Checks if the currently logged-in referee's email is verified.
     * Automatically reloads user state before checking to get the latest status.
     * @return True if a user is logged in and their email is verified, false otherwise.
     */
    suspend fun isCurrentUserEmailVerified(): Boolean
}
