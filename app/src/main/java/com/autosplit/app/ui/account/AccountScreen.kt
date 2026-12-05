package com.autosplit.app.ui.account

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.autosplit.app.BuildConfig
import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.core.motion.AutoSplitMotion
import com.autosplit.app.core.motion.PressWeight
import com.autosplit.app.core.motion.elasticClickable
import com.autosplit.app.core.motion.elasticDirectionalPress
import com.autosplit.app.core.motion.rememberReducedMotionEnabled
import com.autosplit.app.core.ui.FaIcon
import com.autosplit.app.core.ui.FaSolidIcon
import com.autosplit.app.core.ui.LedgerErrorCard
import com.autosplit.app.core.ui.PressIconButton
import com.autosplit.app.core.ui.SpringButton
import com.autosplit.app.core.ui.SpringOutlinedButton
import com.autosplit.app.core.ui.SpringSegmentedControl
import com.autosplit.app.data.local.prefs.SessionState
import com.autosplit.app.data.remote.RemoteResult
import com.autosplit.app.domain.model.HouseholdLedgerSnapshot
import com.autosplit.app.domain.model.LoadState
import com.autosplit.app.domain.model.RentPaymentStatus
import com.autosplit.app.ui.UpdateCheckUiState
import com.autosplit.app.ui.home.formatYearMonthLabel
import com.autosplit.app.ui.theme.AutoSplitSpacing
import com.autosplit.app.ui.theme.LocalAutoSplitDarkTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun AccountScreen(
    ledgerState: LoadState<HouseholdLedgerSnapshot>,
    session: SessionState?,
    updateCheckState: UpdateCheckUiState,
    onBack: () -> Unit,
    onRetryLoad: () -> Unit,
    onSavePaymentDetails: suspend (
        householdId: String,
        signedInMemberId: String,
        upiId: String?,
        qrStoragePath: String?
    ) -> Result<Unit>,
    onToggleRentReminders: (Boolean) -> Unit,
    onToggleShakeToAdd: (Boolean) -> Unit = {},
    onSelectDarkTheme: (Boolean) -> Unit = {},
    onMarkMyRentPaid: () -> Unit = {},
    onOpenBills: () -> Unit = {},
    onOpenImports: () -> Unit = {},
    onChangePassword: suspend (String) -> RemoteResult<Unit>,
    onCheckForUpdate: () -> Unit,
    onDownloadAndInstallUpdate: (android.content.Context, com.autosplit.app.domain.model.AppUpdateInfo) -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotionEnabled()
    val snapshot = (ledgerState as? LoadState.Ready)?.data

    var upiInput by rememberSaveable { mutableStateOf("") }
    var qrPathInput by rememberSaveable { mutableStateOf("") }
    var paymentSavedMessage by remember { mutableStateOf<String?>(null) }

    var shakeDetailsExpanded by rememberSaveable { mutableStateOf(false) }

    var newPassword by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var passwordMessage by remember { mutableStateOf<String?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    var isChangingPassword by remember { mutableStateOf(false) }

    var hasNotifPermission by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPermission = granted
    }

    LaunchedEffect(snapshot?.signedInMember?.id) {
        snapshot?.signedInMember?.let { me ->
            if (upiInput.isEmpty() && !me.upiId.isNullOrBlank()) {
                upiInput = me.upiId
            }
            if (qrPathInput.isEmpty() && !me.qrStoragePath.isNullOrBlank()) {
                qrPathInput = me.qrStoragePath
            }
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = AutoSplitSpacing.ScreenHorizontal, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PressIconButton(onClick = onBack) {
                        FaIcon(
                            icon = FaSolidIcon.ARROW_LEFT,
                            contentDescription = "Back",
                            size = 18.dp,
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Text(
                        text = "Account & payment",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .imePadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            when (ledgerState) {
                is LoadState.Loading -> {
                    Text(
                        text = "Loading account…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp)
                    )
                }
                is LoadState.Error -> {
                    Box(modifier = Modifier.padding(AutoSplitSpacing.ScreenHorizontal)) {
                        LedgerErrorCard(
                            title = "Could not load account",
                            message = ledgerState.message,
                            onRetry = onRetryLoad
                        )
                    }
                }
                is LoadState.Ready -> {
                    val data = ledgerState.data
                    val cardShape = RoundedCornerShape(20.dp)
                    Column(
                        modifier = Modifier
                            .widthIn(max = AutoSplitSpacing.MaxContentWidth)
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = AutoSplitSpacing.ScreenHorizontal, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        // 1. Account & room details
                        AccountSectionGroup(title = "Account & room") {
                            Surface(
                                shape = cardShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = data.household.name,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    Text(
                                        text = "${data.signedInMember.displayName} (You) · ${data.household.currency} · ${data.household.timezone}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "Configured rent: ${PaiseMath.formatPaiseToRupees(data.household.monthlyRentPerPersonPaise)} / person (${PaiseMath.formatPaiseToRupees(data.household.monthlyRentTotalPaise)} total)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                    Text(
                                        text = "Roommates",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    data.members.sortedBy { it.sortOrder }.forEach { member ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = if (member.id == data.signedInMember.id) {
                                                    "${member.displayName} (You)"
                                                } else {
                                                    member.displayName
                                                },
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                            if (member.contact.isNotBlank()) {
                                                Text(
                                                    text = member.contact,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 2. Payment information
                        AccountSectionGroup(title = "Payment information") {
                            Surface(
                                shape = cardShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = "My UPI receive details",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    Text(
                                        text = "Only you can update your UPI ID or receive QR. Roommates see this only when settling a balance owed to you.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    OutlinedTextField(
                                        value = upiInput,
                                        onValueChange = { upiInput = it },
                                        label = { Text("UPI ID (e.g. name@okicici)") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        colors = fieldColors,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = qrPathInput,
                                        onValueChange = { qrPathInput = it },
                                        label = { Text("Receive QR reference / storage path (optional)") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        colors = fieldColors,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (paymentSavedMessage != null) {
                                        Text(
                                            text = paymentSavedMessage.orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    SpringButton(
                                        onClick = {
                                            scope.launch(Dispatchers.Main.immediate) {
                                                onSavePaymentDetails(
                                                    data.household.id,
                                                    data.signedInMember.id,
                                                    upiInput,
                                                    qrPathInput
                                                ).onSuccess {
                                                    paymentSavedMessage = "Payment details saved."
                                                }
                                            }
                                        },
                                        shape = RoundedCornerShape(50),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Save my payment details", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }

                        // 3. Appearance
                        val isDark = LocalAutoSplitDarkTheme.current
                        AccountSectionGroup(title = "Appearance") {
                            Surface(
                                shape = cardShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Initialized from your device theme on first use and remembered across restarts.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    SpringSegmentedControl(
                                        options = listOf(false, true),
                                        selectedOption = isDark,
                                        optionLabel = { dark -> if (dark) "Dark" else "Light" },
                                        onSelectOption = onSelectDarkTheme,
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    )
                                }
                            }
                        }

                        // 4. Monthly rent information
                        AccountSectionGroup(title = "Monthly rent") {
                            Surface(
                                shape = cardShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                val currentRent = data.currentMonthRentStatus
                                val isPaid = currentRent.status == RentPaymentStatus.PAID
                                val myRentHistory = data.allRentStatuses
                                    .filter { it.memberId == data.signedInMember.id }
                                    .sortedByDescending { it.yearMonth }
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Current month",
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = if (isPaid) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.tertiaryContainer
                                            },
                                            contentColor = if (isPaid) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onTertiaryContainer
                                            }
                                        ) {
                                            Text(
                                                text = "${formatYearMonthLabel(currentRent.yearMonth)} · ${if (isPaid) "Paid" else "Unpaid"}",
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Your rent",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = PaiseMath.formatPaiseToRupees(data.household.monthlyRentPerPersonPaise),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Room total",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = PaiseMath.formatPaiseToRupees(data.household.monthlyRentTotalPaise),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                    }
                                    if (!isPaid) {
                                        SpringButton(
                                            onClick = onMarkMyRentPaid,
                                            shape = RoundedCornerShape(50),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                            ),
                                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            FaIcon(icon = FaSolidIcon.CHECK, contentDescription = null, size = 13.dp)
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "Mark my rent paid (${PaiseMath.formatPaiseToRupees(data.household.monthlyRentPerPersonPaise)} · ${formatYearMonthLabel(currentRent.yearMonth)})",
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                    }
                                    SpringOutlinedButton(
                                        onClick = onOpenBills,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        FaIcon(icon = FaSolidIcon.BUILDING, contentDescription = null, size = 13.dp)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Open Bills & rent")
                                    }
                                    SpringOutlinedButton(
                                        onClick = onOpenImports,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        FaIcon(icon = FaSolidIcon.RECEIPT, contentDescription = null, size = 13.dp)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Imports, inbox & connectors")
                                    }
                                    if (myRentHistory.isNotEmpty()) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                        Text(
                                            text = "Rent history",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        myRentHistory.take(6).forEach { record ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = formatYearMonthLabel(record.yearMonth),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Text(
                                                    text = "${PaiseMath.formatPaiseToRupees(record.amountPaise)} · ${if (record.status == RentPaymentStatus.PAID) "Paid" else "Unpaid"}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 5. Shake-to-add settings (short summary + expandable Android background info)
                        AccountSectionGroup(title = "Shortcuts & reminders") {
                            Surface(
                                shape = cardShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    val shakeEnabled = session?.shakeToAddEnabled ?: true
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .toggleable(
                                                value = shakeEnabled,
                                                role = Role.Switch,
                                                onValueChange = onToggleShakeToAdd
                                            )
                                            .elasticDirectionalPress(
                                                weight = PressWeight.LIGHT,
                                                shape = RoundedCornerShape(14.dp)
                                            )
                                            .padding(vertical = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            FaIcon(
                                                icon = FaSolidIcon.MOBILE_SCREEN_BUTTON,
                                                contentDescription = null,
                                                size = 18.dp,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    text = "Shake to add amount",
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                                )
                                                Text(
                                                    text = "Shake while Auto Split is open on screen.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Switch(
                                            checked = shakeEnabled,
                                            onCheckedChange = null
                                        )
                                    }

                                    // Expandable technical details for Android background restrictions
                                    val infoChevronRot by animateFloatAsState(
                                        targetValue = if (shakeDetailsExpanded) 180f else 0f,
                                        animationSpec = if (reducedMotion) snap() else AutoSplitMotion.buttonReleaseSpring(),
                                        label = "shakeInfoChevron"
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .elasticClickable(
                                                weight = PressWeight.LIGHT,
                                                shape = RoundedCornerShape(12.dp),
                                                role = Role.Button,
                                                onClick = { shakeDetailsExpanded = !shakeDetailsExpanded }
                                            )
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "About background shake & launcher shortcut",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            FaIcon(
                                                icon = FaSolidIcon.CHEVRON_DOWN,
                                                contentDescription = if (shakeDetailsExpanded) "Collapse details" else "Expand details",
                                                size = 12.dp,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.graphicsLayer { rotationZ = infoChevronRot }
                                            )
                                        }
                                    }
                                    AnimatedVisibility(
                                        visible = shakeDetailsExpanded,
                                        enter = if (reducedMotion) androidx.compose.animation.EnterTransition.None else {
                                            expandVertically(AutoSplitMotion.expandableSizeSpring()) +
                                                fadeIn(AutoSplitMotion.contentFadeTween())
                                        },
                                        exit = if (reducedMotion) androidx.compose.animation.ExitTransition.None else {
                                            shrinkVertically(AutoSplitMotion.expandableSizeSpring()) +
                                                fadeOut(AutoSplitMotion.contentFadeTween(130))
                                        }
                                    ) {
                                        Text(
                                            text = "Background shake detection is not active when Auto Split is closed or terminated under Android 16 sensor and background execution restrictions. Long-press the Auto Split app icon anytime to use the Add expense launcher shortcut.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 4.dp)
                                        )
                                    }

                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                                    // 6. Rent reminders
                                    val remindersEnabled = session?.rentRemindersEnabled ?: true
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .toggleable(
                                                value = remindersEnabled,
                                                role = Role.Switch,
                                                onValueChange = onToggleRentReminders
                                            )
                                            .elasticDirectionalPress(
                                                weight = PressWeight.LIGHT,
                                                shape = RoundedCornerShape(14.dp)
                                            )
                                            .padding(vertical = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = "Rent reminders (1st, 3rd, 5th)",
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                            )
                                            Text(
                                                text = "Stops automatically as soon as you mark monthly rent paid.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Switch(
                                            checked = remindersEnabled,
                                            onCheckedChange = null
                                        )
                                    }
                                    if (!hasNotifPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        SpringOutlinedButton(
                                            onClick = {
                                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("Allow notification permission")
                                        }
                                    }
                                }
                            }
                        }

                        // 7. Security
                        AccountSectionGroup(title = "Security") {
                            Surface(
                                shape = cardShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Change password",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    OutlinedTextField(
                                        value = newPassword,
                                        onValueChange = { newPassword = it },
                                        label = { Text("New password") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        colors = fieldColors,
                                        visualTransformation = PasswordVisualTransformation(),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = confirmPassword,
                                        onValueChange = { confirmPassword = it },
                                        label = { Text("Confirm new password") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        colors = fieldColors,
                                        visualTransformation = PasswordVisualTransformation(),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (passwordError != null) {
                                        Text(
                                            text = passwordError.orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                    if (passwordMessage != null) {
                                        Text(
                                            text = passwordMessage.orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    SpringOutlinedButton(
                                        onClick = {
                                            if (newPassword.length < 8) {
                                                passwordError = "Use at least 8 characters."
                                                return@SpringOutlinedButton
                                            }
                                            if (newPassword != confirmPassword) {
                                                passwordError = "Passwords do not match."
                                                return@SpringOutlinedButton
                                            }
                                            scope.launch(Dispatchers.Main.immediate) {
                                                isChangingPassword = true
                                                passwordError = null
                                                passwordMessage = null
                                                when (val res = onChangePassword(newPassword)) {
                                                    is RemoteResult.Success -> {
                                                        passwordMessage = "Password updated."
                                                        newPassword = ""
                                                        confirmPassword = ""
                                                    }
                                                    is RemoteResult.Failure -> {
                                                        passwordError = res.message
                                                    }
                                                }
                                                isChangingPassword = false
                                            }
                                        },
                                        enabled = newPassword.isNotBlank() && confirmPassword.isNotBlank() && !isChangingPassword,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(if (isChangingPassword) "Updating…" else "Update password")
                                    }
                                }
                            }
                        }

                        // 8. Application information & Sign out
                        AccountSectionGroup(title = "Application") {
                            Surface(
                                shape = cardShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    val buildLabel = if (BuildConfig.IS_DEBUG_BUILD) "Debug build" else "Signed release"
                                    Text(
                                        text = "App version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · $buildLabel",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    Text(
                                        text = "Queued offline operations: ${data.pendingOperationsCount}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    when (updateCheckState) {
                                        is UpdateCheckUiState.Idle -> Unit
                                        is UpdateCheckUiState.Checking -> Text("Checking release manifest…", style = MaterialTheme.typography.bodySmall)
                                        is UpdateCheckUiState.UpToDate -> Text("You are on the latest version.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                        is UpdateCheckUiState.Available -> {
                                            Text(
                                                text = "Update ${updateCheckState.info.versionName} available: ${updateCheckState.info.releaseNotes}",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                            SpringButton(
                                                onClick = { onDownloadAndInstallUpdate(context, updateCheckState.info) },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text("Download & install ${updateCheckState.info.versionName}")
                                            }
                                        }
                                        is UpdateCheckUiState.Downloading -> Text("Downloading and verifying SHA-256…", style = MaterialTheme.typography.bodySmall)
                                        is UpdateCheckUiState.Error -> Text(updateCheckState.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                    }
                                    SpringOutlinedButton(
                                        onClick = onCheckForUpdate,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        FaIcon(icon = FaSolidIcon.CLOUD_ARROW_DOWN, contentDescription = null, size = 14.dp)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Check for GitHub update")
                                    }
                                }
                            }

                            SpringOutlinedButton(
                                onClick = onSignOut,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                            ) {
                                FaIcon(
                                    icon = FaSolidIcon.RIGHT_FROM_BRACKET,
                                    contentDescription = null,
                                    size = 14.dp,
                                    tint = MaterialTheme.colorScheme.error
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Sign out", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountSectionGroup(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        content()
    }
}
