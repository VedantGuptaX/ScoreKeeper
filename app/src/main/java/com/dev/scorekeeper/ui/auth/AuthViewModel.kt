package com.dev.scorekeeper.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dev.scorekeeper.data.repository.AuthRepository
import com.dev.scorekeeper.data.repository.EmailNotVerifiedException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * AuthViewModel manages the UI state and authentication logic for the AuthScreen.
 * It interacts with AuthRepository to perform login and signup operations,
 * and now enforces email verification.
 *
 * @param authRepository The repository responsible for Firebase Authentication operations.
 */
@HiltViewModel
class AuthViewModel @Inject constructor(
    private val authRepository: AuthRepository
) : ViewModel() {

    // MutableStateFlow to hold the UI state of the authentication process.
    private val _authState = MutableStateFlow<AuthState>(AuthState.Idle)
    val authState: StateFlow<AuthState> = _authState

    /**
     * Attempts to log in the referee with the provided email and password.
     * If login is successful, it then checks if the email is verified.
     * Updates the authState Flow based on the outcome.
     *
     * @param email The email address of the referee.
     * @param password The password of the referee.
     */
    fun login(email: String, password: String) {
        viewModelScope.launch {
            _authState.value = AuthState.Loading
            try {
                val loginSuccess = authRepository.loginReferee(email, password)
                if (loginSuccess) {
                    // Check email verification status immediately after successful login
                    if (authRepository.isCurrentUserEmailVerified()) {
                        _authState.value = AuthState.Success // Logged in and verified
                    } else {
                        // Email is not verified, require verification
                        _authState.value = AuthState.EmailVerificationRequired("Please verify your email to continue.")
                    }
                } else {
                    _authState.value = AuthState.Error("Invalid credentials or unexpected error during login.")
                }
            } catch (e: EmailNotVerifiedException) {
                _authState.value = AuthState.EmailVerificationRequired(e.message ?: "Please verify your email to continue.")
            } catch (e: Exception) {
                _authState.value = AuthState.Error(e.localizedMessage ?: "Login failed. An unknown error occurred.")
            }
        }
    }

    /**
     * Attempts to sign up a new referee with the provided email and password.
     * If successful, it sends a verification email and sets the state to SignupSuccess.
     *
     * @param email The new referee's email address.
     * @param password The new referee's password.
     */
    fun signup(email: String, password: String) {
        viewModelScope.launch {
            _authState.value = AuthState.Loading
            try {
                val signupSuccess = authRepository.signupReferee(email, password)
                if (signupSuccess) {
                    _authState.value = AuthState.SignupSuccess // Signup successful (verification email sent by repo)
                } else {
                    _authState.value = AuthState.Error("Signup failed due to an unexpected error.")
                }
            } catch (e: Exception) {
                _authState.value = AuthState.Error(e.localizedMessage ?: "Signup failed. An unknown error occurred.")
            }
        }
    }

    /**
     * Attempts to resend the email verification link to the currently logged-in user.
     */
    fun resendVerificationEmail() {
        viewModelScope.launch {
            _authState.value = AuthState.Loading // Indicate loading while sending
            try {
                authRepository.sendEmailVerification()
                _authState.value = AuthState.EmailVerificationSent("Verification email sent! Please check your inbox.")
            } catch (e: Exception) {
                _authState.value = AuthState.Error(e.localizedMessage ?: "Failed to resend verification email.")
            }
        }
    }

    /**
     * Reloads the user's status and checks if the email is now verified.
     * This is typically called when the user returns to the app after clicking the verification link.
     */
    fun checkEmailVerificationStatus() {
        viewModelScope.launch {
            _authState.value = AuthState.Loading // Indicate loading while checking status
            try {
                if (authRepository.isCurrentUserEmailVerified()) {
                    _authState.value = AuthState.Success // Email is now verified, proceed
                } else {
                    _authState.value = AuthState.EmailVerificationRequired("Email not yet verified. Please check your email or resend.")
                }
            } catch (e: Exception) {
                _authState.value = AuthState.Error(e.localizedMessage ?: "Failed to check verification status.")
            }
        }
    }

    /**
     * Resets the authentication state to Idle, typically after an error, a successful operation,
     * or a navigation event. This prepares the screen for a new attempt or interaction.
     */
    fun resetAuthState() {
        _authState.value = AuthState.Idle
    }

    /**
     * Checks if a user is already logged in (e.g., from a previous session).
     * This can be used on app startup to decide where to navigate.
     */
    fun isUserLoggedIn(): Boolean {
        return authRepository.isRefereeLoggedIn()
    }

    /**
     * Provides the current user's email verification status.
     * Call this only if you know a user is logged in.
     */
    suspend fun isUserEmailVerifiedImmediately(): Boolean {
        return authRepository.isCurrentUserEmailVerified()
    }
}

/**
 * Sealed class to represent the various states of the authentication process.
 * Now includes states for email verification.
 */
sealed class AuthState {
    object Idle : AuthState() // Initial state, or after a successful/failed attempt
    object Loading : AuthState() // Authentication process is ongoing
    object Success : AuthState() // Login was successful AND email verified
    object SignupSuccess : AuthState() // Signup was successful (verification email sent)
    data class EmailVerificationRequired(val message: String) : AuthState() // Make sure this is present and correct
    data class EmailVerificationSent(val message: String) : AuthState() // Make sure this is present and correct
    data class Error(val message: String) : AuthState() // Authentication failed with an error message
}
