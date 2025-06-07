package com.dev.scorekeeper.data.repository

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Implementation of AuthRepository that uses Firebase Authentication for referee login and signup,
 * and now includes sending email verification after signup.
 * This class handles direct interaction with the FirebaseAuth SDK.
 *
 * @param firebaseAuth The FirebaseAuth instance, typically provided via Dependency Injection.
 */
@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val firebaseAuth: FirebaseAuth
) : AuthRepository {

    /**
     * Attempts to register a new referee with Firebase Authentication.
     * If successful, it also sends an email verification link to the registered email.
     *
     * @param email The new referee's email address.
     * @param password The new referee's password.
     * @return True if registration is successful and verification email is sent, false otherwise.
     * @throws Exception with a specific message on signup failure (e.g., email already in use, weak password).
     */
    override suspend fun signupReferee(email: String, password: String): Boolean {
        return try {
            val authResult = firebaseAuth.createUserWithEmailAndPassword(email, password).await()
            // After successful user creation, send email verification
            authResult.user?.sendEmailVerification()?.await()
            true // Signup successful and verification email sent
        } catch (e: FirebaseAuthUserCollisionException) {
            throw Exception("This email address is already registered.")
        } catch (e: FirebaseAuthInvalidCredentialsException) {
            throw Exception("Password is too weak. Please choose a stronger password (min 6 characters).")
        } catch (e: Exception) {
            throw Exception(e.localizedMessage ?: "Signup failed. An unknown error occurred.")
        }
    }

    /**
     * Attempts to log in a referee using Firebase Authentication.
     *
     * @param email The referee's email address.
     * @param password The referee's password.
     * @return True if login is successful.
     * @throws Exception with a specific message on login failure (e.g., invalid credentials, no user found).
     */
    override suspend fun loginReferee(email: String, password: String): Boolean {
        return try {
            firebaseAuth.signInWithEmailAndPassword(email, password).await()
            true // Login successful
        } catch (e: FirebaseAuthInvalidCredentialsException) {
            throw Exception("Invalid password. Please try again.")
        } catch (e: FirebaseAuthInvalidUserException) {
            throw Exception("No referee found with this email. Please check your email.")
        } catch (e: Exception) {
            throw Exception(e.localizedMessage ?: "Login failed. Please try again later.")
        }
    }

    /**
     * Checks if a referee is currently logged in.
     * @return True if a referee session exists, false otherwise.
     */
    override fun isRefereeLoggedIn(): Boolean {
        return firebaseAuth.currentUser != null
    }

    /**
     * Logs out the currently authenticated referee.
     */
    override fun logoutReferee() {
        firebaseAuth.signOut()
    }

    /**
     * Sends an email verification link to the current user.
     * @throws Exception if sending fails or no user is logged in.
     */
    override suspend fun sendEmailVerification() {
        try {
            firebaseAuth.currentUser?.sendEmailVerification()?.await()
        } catch (e: Exception) {
            throw Exception(e.localizedMessage ?: "Failed to send verification email.")
        }
    }

    /**
     * Reloads the current user's authentication state from Firebase.
     * This is useful to refresh the isEmailVerified property without re-logging in.
     * @throws Exception if reloading fails or no user is logged in.
     */
    override suspend fun reloadCurrentUser() {
        try {
            firebaseAuth.currentUser?.reload()?.await()
        } catch (e: Exception) {
            throw Exception(e.localizedMessage ?: "Failed to refresh user status.")
        }
    }

    /**
     * Checks if the currently logged-in referee's email is verified.
     * Automatically reloads user state before checking to get the latest status.
     * @return True if a user is logged in and their email is verified, false otherwise.
     */
    override suspend fun isCurrentUserEmailVerified(): Boolean {
        return try {
            firebaseAuth.currentUser?.reload()?.await() // Reload to get latest status
            firebaseAuth.currentUser?.isEmailVerified == true
        } catch (e: Exception) {
            // Log the error but don't crash, assume not verified if reload fails
            println("Error reloading user for email verification check: ${e.localizedMessage}")
            false
        }
    }
}
