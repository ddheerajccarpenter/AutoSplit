package com.autosplit.app.ui.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.autosplit.app.core.ui.PressTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.core.ui.FaIcon
import com.autosplit.app.core.ui.FaSolidIcon
import com.autosplit.app.core.ui.LedgerErrorCard
import com.autosplit.app.core.ui.SpringButton
import com.autosplit.app.data.remote.RemoteResult
import com.autosplit.app.data.repository.AutoSplitRepository
import com.autosplit.app.domain.model.HouseholdDefaults
import com.autosplit.app.ui.theme.AutoSplitSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private enum class AuthScreenMode {
    SIGN_IN,
    FORGOT_PASSWORD
}

@Composable
fun OnboardingScreen(
    repository: AutoSplitRepository,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var mode by rememberSaveable { mutableStateOf(AuthScreenMode.SIGN_IN) }

    // All inputs start strictly blank — zero demo credentials or roommate names
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var recoveryEmail by rememberSaveable { mutableStateOf("") }

    var isSubmitting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
    )

    fun submitSignIn() {
        if (email.isBlank() || password.isBlank() || isSubmitting) return
        scope.launch(Dispatchers.Main.immediate) {
            isSubmitting = true
            errorMessage = null
            infoMessage = null
            when (val res = repository.signInWithEmail(email.trim(), password)) {
                is RemoteResult.Success -> Unit
                is RemoteResult.Failure -> errorMessage = res.message
            }
            isSubmitting = false
        }
    }

    fun submitRecovery() {
        if (recoveryEmail.isBlank() || isSubmitting) return
        scope.launch(Dispatchers.Main.immediate) {
            isSubmitting = true
            errorMessage = null
            infoMessage = null
            when (val res = repository.recoverPassword(recoveryEmail.trim())) {
                is RemoteResult.Success -> {
                    infoMessage = "Password reset link sent if an account exists for ${recoveryEmail.trim()}."
                }
                is RemoteResult.Failure -> errorMessage = res.message
            }
            isSubmitting = false
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = AutoSplitSpacing.MaxContentWidth)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AutoSplitSpacing.ScreenHorizontal, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Auto Split",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onBackground
            )

            Text(
                text = when (mode) {
                    AuthScreenMode.SIGN_IN -> "Sign in"
                    AuthScreenMode.FORGOT_PASSWORD -> "Reset password"
                },
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground
            )

            Text(
                text = when (mode) {
                    AuthScreenMode.SIGN_IN -> "Sign in with your invited household account."
                    AuthScreenMode.FORGOT_PASSWORD -> "Enter your account email to receive a password recovery link."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (errorMessage != null) {
                LedgerErrorCard(
                    title = when (mode) {
                        AuthScreenMode.SIGN_IN -> "Sign-in failed"
                        AuthScreenMode.FORGOT_PASSWORD -> "Recovery failed"
                    },
                    message = errorMessage.orEmpty(),
                    onRetry = {
                        when (mode) {
                            AuthScreenMode.SIGN_IN -> submitSignIn()
                            AuthScreenMode.FORGOT_PASSWORD -> submitRecovery()
                        }
                    }
                )
            }

            if (infoMessage != null) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = infoMessage.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }

            when (mode) {
                AuthScreenMode.SIGN_IN -> {
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Email") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = fieldColors,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        PressTextButton(
                            onClick = {
                                recoveryEmail = email
                                errorMessage = null
                                infoMessage = null
                                mode = AuthScreenMode.FORGOT_PASSWORD
                            }
                        ) {
                            Text("Forgot password?")
                        }
                    }

                    SpringButton(
                        onClick = ::submitSignIn,
                        enabled = email.isNotBlank() && password.isNotBlank() && !isSubmitting,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                    ) {
                        Text(
                            text = if (isSubmitting) "Signing in…" else "Sign in",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                AuthScreenMode.FORGOT_PASSWORD -> {
                    OutlinedTextField(
                        value = recoveryEmail,
                        onValueChange = { recoveryEmail = it },
                        label = { Text("Account email") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Done
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    SpringButton(
                        onClick = ::submitRecovery,
                        enabled = recoveryEmail.isNotBlank() && !isSubmitting,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                    ) {
                        Text(
                            text = if (isSubmitting) "Sending…" else "Send recovery email",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    PressTextButton(
                        onClick = {
                            errorMessage = null
                            infoMessage = null
                            mode = AuthScreenMode.SIGN_IN
                        }
                    ) {
                        Text("Back to sign in")
                    }
                }
            }
        }
    }
}
