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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import kotlinx.coroutines.launch

private enum class OnboardingMode(val label: String) {
    CREATE_HOUSEHOLD("New household"),
    SIGN_IN("Remote sign in")
}

@Composable
fun OnboardingScreen(
    repository: AutoSplitRepository,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var mode by rememberSaveable { mutableStateOf(OnboardingMode.CREATE_HOUSEHOLD) }

    // All inputs start strictly blank — never pre-filled with demo names
    var householdName by rememberSaveable { mutableStateOf("") }
    var yourName by rememberSaveable { mutableStateOf("") }
    var yourContact by rememberSaveable { mutableStateOf("") }
    var roommateTwoName by rememberSaveable { mutableStateOf("") }
    var roommateTwoContact by rememberSaveable { mutableStateOf("") }
    var roommateThreeName by rememberSaveable { mutableStateOf("") }
    var roommateThreeContact by rememberSaveable { mutableStateOf("") }

    var remoteIdentifier by rememberSaveable { mutableStateOf("") }
    var remoteCredential by rememberSaveable { mutableStateOf("") }

    var isSubmitting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
    )

    val canCreateHousehold = householdName.isNotBlank() &&
        yourName.isNotBlank() &&
        roommateTwoName.isNotBlank() &&
        roommateThreeName.isNotBlank() &&
        !isSubmitting

    val canSignIn = remoteIdentifier.isNotBlank() && remoteCredential.isNotBlank() && !isSubmitting

    fun submitCreateHousehold() {
        if (!canCreateHousehold) return
        scope.launch {
            isSubmitting = true
            errorMessage = null
            val res = repository.createHousehold(
                householdName = householdName,
                signedInName = yourName,
                signedInContact = yourContact,
                roommateTwoName = roommateTwoName,
                roommateTwoContact = roommateTwoContact,
                roommateThreeName = roommateThreeName,
                roommateThreeContact = roommateThreeContact
            )
            res.onFailure { err ->
                errorMessage = err.message ?: "Unable to create household."
            }
            isSubmitting = false
        }
    }

    fun submitRemoteSignIn() {
        if (!canSignIn) return
        scope.launch {
            isSubmitting = true
            errorMessage = null
            when (val res = repository.signInRemotely(remoteIdentifier.trim(), remoteCredential)) {
                is RemoteResult.Success -> Unit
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
                .padding(horizontal = AutoSplitSpacing.ScreenHorizontal, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Auto Split",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Set up your three-roommate household to track shared purchases and balances.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                OnboardingMode.entries.forEachIndexed { index, item ->
                    SegmentedButton(
                        selected = mode == item,
                        onClick = {
                            mode = item
                            errorMessage = null
                        },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = OnboardingMode.entries.size
                        ),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    ) {
                        Text(text = item.label, maxLines = 1)
                    }
                }
            }

            if (errorMessage != null) {
                LedgerErrorCard(
                    title = if (mode == OnboardingMode.SIGN_IN) "Sign-in unavailable" else "Check household details",
                    message = errorMessage.orEmpty(),
                    onRetry = {
                        if (mode == OnboardingMode.SIGN_IN) submitRemoteSignIn() else submitCreateHousehold()
                    }
                )
            }

            if (mode == OnboardingMode.CREATE_HOUSEHOLD) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        FaIcon(
                            icon = FaSolidIcon.BUILDING,
                            contentDescription = null,
                            size = 18.dp,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Configured monthly rent",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${PaiseMath.formatPaiseToRupees(HouseholdDefaults.MONTHLY_RENT_PER_PERSON_PAISE)} per person · ${
                                    PaiseMath.formatPaiseToRupees(HouseholdDefaults.MONTHLY_RENT_TOTAL_PAISE)
                                } total for 3 roommates",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = householdName,
                    onValueChange = { householdName = it },
                    label = { Text("Household / Flat name") },
                    singleLine = true,
                    colors = textFieldColors,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Roommate 1 (You)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                OutlinedTextField(
                    value = yourName,
                    onValueChange = { yourName = it },
                    label = { Text("Your full name") },
                    singleLine = true,
                    colors = textFieldColors,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = yourContact,
                    onValueChange = { yourContact = it },
                    label = { Text("Email or phone (optional)") },
                    singleLine = true,
                    colors = textFieldColors,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Roommate 2",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                OutlinedTextField(
                    value = roommateTwoName,
                    onValueChange = { roommateTwoName = it },
                    label = { Text("Roommate 2 name") },
                    singleLine = true,
                    colors = textFieldColors,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = roommateTwoContact,
                    onValueChange = { roommateTwoContact = it },
                    label = { Text("Email or phone (optional)") },
                    singleLine = true,
                    colors = textFieldColors,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Roommate 3",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                OutlinedTextField(
                    value = roommateThreeName,
                    onValueChange = { roommateThreeName = it },
                    label = { Text("Roommate 3 name") },
                    singleLine = true,
                    colors = textFieldColors,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = roommateThreeContact,
                    onValueChange = { roommateThreeContact = it },
                    label = { Text("Email or phone (optional)") },
                    singleLine = true,
                    colors = textFieldColors,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(4.dp))
                SpringButton(
                    onClick = ::submitCreateHousehold,
                    enabled = canCreateHousehold,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FaIcon(
                        icon = FaSolidIcon.USERS,
                        contentDescription = null,
                        size = 16.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isSubmitting) "Creating household..." else "Continue to Auto Split",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            } else {
                OutlinedTextField(
                    value = remoteIdentifier,
                    onValueChange = { remoteIdentifier = it },
                    label = { Text("Email or phone") },
                    singleLine = true,
                    colors = textFieldColors,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = remoteCredential,
                    onValueChange = { remoteCredential = it },
                    label = { Text("Password or verification code") },
                    singleLine = true,
                    colors = textFieldColors,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth()
                )
                SpringButton(
                    onClick = ::submitRemoteSignIn,
                    enabled = canSignIn,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isSubmitting) "Signing in..." else "Sign in",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}
