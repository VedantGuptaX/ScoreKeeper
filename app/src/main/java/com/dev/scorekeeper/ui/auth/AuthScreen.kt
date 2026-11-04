package com.dev.scorekeeper.ui.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import com.dev.scorekeeper.navigation.AppRoutes
import com.dev.scorekeeper.ui.common.CustomButton
import com.dev.scorekeeper.ui.common.LoadingScreen
import com.dev.scorekeeper.ui.theme.ScoreKeeperTheme
import com.dev.scorekeeper.ui.theme.White // Your custom White color from Color.kt
import androidx.lifecycle.compose.collectAsStateWithLifecycle // Import for observing StateFlow
import androidx.hilt.navigation.compose.hiltViewModel // Import for injecting ViewModel
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color // Import Color for specific text highlights

/**
 * AuthScreen Composable for referee login and signup.
 * It provides UI for entering email and password, and buttons for both actions,
 * with a toggle between login and signup modes. It also handles email verification flow.
 *
 * @param navController The NavController for navigation actions.
 * @param authViewModel The ViewModel responsible for handling authentication logic,
 * provided by Hilt.
 */
@OptIn(ExperimentalMaterial3Api::class) // Required for OutlinedTextField
@Composable
fun AuthScreen(
    navController: NavController,
    authViewModel: AuthViewModel = hiltViewModel() // Hilt injects the ViewModel here
) {
    // State variables to hold user input for email and password
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    // State to toggle between login and signup mode
    var isLoginMode by remember { mutableStateOf(true) } // True for login, false for signup

    // Collect the authState from the ViewModel.
    val authState by authViewModel.authState.collectAsStateWithLifecycle()

    // Manage a local message to show at the bottom for verification flows or general info
    var infoMessage by remember { mutableStateOf<String?>(null) }
    // State to explicitly control if verification message should be red (as requested by user)
    var isInfoMessageRed by remember { mutableStateOf(false) }

    // Effect to observe authState changes and react (e.g., navigate on success, show messages)
    LaunchedEffect(authState) {
        when (authState) {
            is AuthState.Success -> {
                // Navigate to RefereeDashboard on successful login AND verified email
                infoMessage = null // Clear any info messages
                isInfoMessageRed = false // Reset color
                navController.navigate(AppRoutes.RefereeDashboard.route) {
                    // Pop up to the start destination to prevent back navigation to login
                    popUpTo(AppRoutes.Auth.route) { inclusive = true }
                }
                authViewModel.resetAuthState() // Reset state after navigation
            }
            is AuthState.SignupSuccess -> {
                // On successful signup, show a message, STAY ON SIGNUP MODE
                email = "" // Clear fields for new signup attempt or login later
                password = ""
                infoMessage = "Verification link sent. Please check your email to verify."
                isInfoMessageRed = true // Explicitly set to red as requested
                // Do NOT reset authState here; let the success state persist for the message to show.
                // The next action (e.g., typing in a field) will implicitly clear it or a button click will.
            }
            is AuthState.EmailVerificationRequired -> {
                // Login was successful, but email not verified. Display message.
                infoMessage = (authState as AuthState.EmailVerificationRequired).message
                isInfoMessageRed = true // This message is also critical, keep it red
                // Do NOT reset authState here
            }
            is AuthState.EmailVerificationSent -> {
                // User clicked resend. Display confirmation.
                infoMessage = (authState as AuthState.EmailVerificationSent).message
                isInfoMessageRed = true // Keep resend message red for consistent feedback
                // Do NOT reset authState here
            }
            is AuthState.Error -> {
                // Error occurred. The error message is handled by the `errorMessage` state below.
                // Do NOT clear infoMessage here, as it might be an error message that needs to persist.
                isInfoMessageRed = true // Ensure error messages are red
                // Removed authViewModel.resetAuthState() here to let the error state persist
            }
            AuthState.Idle, AuthState.Loading -> {
                // Clear info message if we are idle or loading
                infoMessage = null
                isInfoMessageRed = false
            }
        }
    }

    // Determine if loading screen should be shown
    val isLoading = authState is AuthState.Loading
    // Determine the error message to display (from AuthState.Error)
    val currentErrorMessage = (authState as? AuthState.Error)?.message

    // Determine if email verification UI should be shown
    val showEmailVerificationUI = authState is AuthState.EmailVerificationRequired || authState is AuthState.EmailVerificationSent

    // Combine error and info messages for display, prioritizing error
    val messageToDisplay = currentErrorMessage ?: infoMessage

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background), // Pure black background
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = when {
                    showEmailVerificationUI -> "Verify Your Email"
                    isLoginMode -> "Referee Login"
                    else -> "Referee Signup"
                },
                color = White,
                fontSize = 32.sp,
                fontWeight = MaterialTheme.typography.headlineLarge.fontWeight
            )

            Spacer(modifier = Modifier.height(32.dp))

            // Info / Error Message Display
            messageToDisplay?.let {
                Text(
                    text = it,
                    color = when {
                        currentErrorMessage != null -> MaterialTheme.colorScheme.error // Red for true errors
                        isInfoMessageRed -> MaterialTheme.colorScheme.error // Red for user-requested info message color
                        else -> White.copy(alpha = 0.8f) // Default white for other info messages
                    },
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(16.dp))
            }


            // Conditional UI based on showEmailVerificationUI
            if (showEmailVerificationUI) {
                // UI for email verification needed
                Text(
                    text = "A verification link has been sent to your email. Please click the link to activate your account. You can log in after verification.",
                    color = White.copy(alpha = 0.7f),
                    fontSize = 16.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 24.dp)
                )

                CustomButton(
                    text = "Resend Verification Email",
                    onClick = { authViewModel.resendVerificationEmail() },
                    modifier = Modifier.fillMaxWidth(0.6f),
                    enabled = !isLoading
                )
                Spacer(modifier = Modifier.height(16.dp))
                CustomButton(
                    text = "I've Verified My Email, Let Me Log In",
                    onClick = {
                        // After verifying, user should go back to login screen to attempt login again
                        isLoginMode = true
                        infoMessage = null
                        isInfoMessageRed = false
                        authViewModel.resetAuthState() // Clear any pending states
                        email = "" // Clear fields to encourage re-entry
                        password = ""
                    },
                    modifier = Modifier.fillMaxWidth(0.6f),
                    enabled = !isLoading
                )
                Spacer(modifier = Modifier.height(16.dp))
                TextButton(onClick = {
                    isLoginMode = true // Switch to login mode
                    infoMessage = null // Clear any info messages
                    isInfoMessageRed = false // Reset color
                    email = "" // Clear fields
                    password = ""
                    authViewModel.resetAuthState() // Reset auth state on mode change
                }) {
                    Text(
                        text = "Go Back to Login",
                        color = White.copy(alpha = 0.8f),
                        fontSize = 14.sp
                    )
                }

            } else {
                // UI for standard login/signup forms
                // Email Input Field
                OutlinedTextField(
                    value = email,
                    onValueChange = { newValue ->
                        email = newValue
                        // Clear error/info message when user starts typing
                        if (currentErrorMessage != null || infoMessage != null) {
                            authViewModel.resetAuthState()
                            infoMessage = null
                            isInfoMessageRed = false
                        }
                    },
                    label = { Text("Email", color = White.copy(alpha = 0.7f)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = White, unfocusedBorderColor = White.copy(alpha = 0.5f),
                        cursorColor = White, focusedTextColor = White, unfocusedTextColor = White,
                        focusedLabelColor = White, unfocusedLabelColor = White.copy(alpha = 0.7f),
                        errorBorderColor = MaterialTheme.colorScheme.error, errorCursorColor = MaterialTheme.colorScheme.error,
                        errorLabelColor = MaterialTheme.colorScheme.error
                    ),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                )

                // Password Input Field
                OutlinedTextField(
                    value = password,
                    onValueChange = { newValue ->
                        password = newValue
                        // Clear error/info message when user starts typing
                        if (currentErrorMessage != null || infoMessage != null) {
                            authViewModel.resetAuthState()
                            infoMessage = null
                            isInfoMessageRed = false
                        }
                    },
                    label = { Text("Password", color = White.copy(alpha = 0.7f)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = White, unfocusedBorderColor = White.copy(alpha = 0.5f),
                        cursorColor = White, focusedTextColor = White, unfocusedTextColor = White,
                        focusedLabelColor = White, unfocusedLabelColor = White.copy(alpha = 0.7f),
                        errorBorderColor = MaterialTheme.colorScheme.error, errorCursorColor = MaterialTheme.colorScheme.error,
                        errorLabelColor = MaterialTheme.colorScheme.error
                    ),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Main Action Button (Login or Signup)
                CustomButton(
                    text = if (isLoginMode) "Login" else "Signup",
                    onClick = {
                        // Clear previous state, messages when trying a new login/signup attempt
                        authViewModel.resetAuthState()
                        infoMessage = null
                        isInfoMessageRed = false
                        if (isLoginMode) {
                            authViewModel.login(email, password)
                        } else {
                            authViewModel.signup(email, password)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(0.6f),
                    enabled = !isLoading
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Toggle Button (Switch between Login and Signup)
                TextButton(onClick = {
                    isLoginMode = !isLoginMode // Toggle the mode
                    email = "" // Clear fields when switching mode
                    password = ""
                    authViewModel.resetAuthState() // Reset auth state on mode change
                    infoMessage = null // Clear any info messages
                    isInfoMessageRed = false // Reset info message color
                }) {
                    Text(
                        text = if (isLoginMode) "Don't have an account? Sign Up" else "Already have an account? Login",
                        color = White.copy(alpha = 0.8f),
                        fontSize = 14.sp
                    )
                }
            }
        }

        // Show loading screen if isLoading is true
        if (isLoading) {
            LoadingScreen()
        }
    }
}

/**
 * Preview for the AuthScreen.
 */
@Preview(showBackground = true)
@Composable
fun AuthScreenPreview() {
    ScoreKeeperTheme {
        AuthScreen(navController = rememberNavController())
    }
}
