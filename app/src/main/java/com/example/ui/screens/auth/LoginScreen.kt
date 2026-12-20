package com.example.ui.screens.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.components.*
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.*

@Composable
fun LoginScreen(
    authViewModel: AuthViewModel
) {
    val state by authViewModel.uiState.collectAsStateWithLifecycle()
    val language by authViewModel.language.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current

    var mobileInput by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var showCenterSetupDialog by remember { mutableStateOf(false) }

    BhoomgaadiScaffold(
        title = strings.appTitle,
        actions = {
            LanguageToggleChip(currentLanguage = language, onToggle = authViewModel::toggleLanguage)
        }
    ) { padding ->
        if (state.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = BhoomgaadiDarkGreen)
            }
            return@BhoomgaadiScaffold
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Spacer(Modifier.height(6.dp))

                // Bhoomgaadi Brand Emblem
                Surface(
                    modifier = Modifier.size(86.dp),
                    shape = CircleShape,
                    color = Color.White,
                    border = BorderStroke(1.5.dp, BhoomgaadiGreen.copy(alpha = 0.35f)),
                    shadowElevation = 2.dp
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.bhoomgaadi_logo),
                        contentDescription = strings.brandName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(4.dp)
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = strings.brandName,
                        style = MaterialTheme.typography.headlineSmall,
                        color = BhoomgaadiDarkGreen,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = strings.brandSubtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        StatusPill(
                            text = if (state.isCenterLinked) strings.centerLinkedBadge else strings.centerNotLinkedBadge,
                            bgColor = if (state.isCenterLinked) BhoomgaadiLightGreen else ProcurementLightOrange,
                            fgColor = if (state.isCenterLinked) BhoomgaadiDarkGreen else ProcurementOrange
                        )
                    }
                }

                if (state.lockoutSecondsRemaining > 0) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = DangerLightRed),
                        border = BorderStroke(1.dp, DangerRed),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.LockClock, contentDescription = null, tint = DangerRed)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "${strings.lockoutPrefix} ${state.lockoutSecondsRemaining}s",
                                color = DangerRed,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                } else if (state.errorMessage != null) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = DangerLightRed),
                        border = BorderStroke(1.dp, DangerRed),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = DangerRed)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                state.errorMessage.orEmpty(),
                                color = DangerRed,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                SectionCard(title = strings.loginTitle) {
                    Text(
                        text = strings.authorizedLoginHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(12.dp))

                    OutlinedTextField(
                        value = mobileInput,
                        onValueChange = {
                            mobileInput = it.trim().take(32)
                            authViewModel.clearError()
                        },
                        label = { Text(strings.mobileOrUsername) },
                        leadingIcon = { Icon(Icons.Filled.PhoneAndroid, contentDescription = null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("login_mobile_input")
                    )
                    Spacer(Modifier.height(10.dp))

                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it.take(64)
                            authViewModel.clearError()
                        },
                        label = { Text(strings.passwordMin6) },
                        leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                        trailingIcon = {
                            IconButton(
                                onClick = { passwordVisible = !passwordVisible },
                                modifier = Modifier.testTag("login_toggle_password")
                            ) {
                                Icon(
                                    imageVector = if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (passwordVisible) "Hide password" else "Show password"
                                )
                            }
                        },
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("login_password_input")
                    )
                    Spacer(Modifier.height(14.dp))

                    FieldActionButton(
                        text = if (state.isBusy) strings.signingIn else strings.signIn,
                        icon = Icons.Filled.Login,
                        color = BhoomgaadiDarkGreen,
                        enabled = !state.isBusy && state.lockoutSecondsRemaining == 0 &&
                            mobileInput.isNotBlank() && password.length >= 4,
                        testTag = "login_submit_button",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { authViewModel.login(mobileInput, password) }
                    )
                }

                // One-time Admin center link setup button (for Google Sheet allowlist + Drive Sync)
                OutlinedButton(
                    onClick = { showCenterSetupDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("login_center_setup_btn")
                ) {
                    Icon(
                        imageVector = if (state.isCenterLinked) Icons.Filled.CloudDone else Icons.Filled.Settings,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = if (state.isCenterLinked) BhoomgaadiDarkGreen else SecondaryBlue
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(strings.centerSetupButton)
                }

                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${strings.brandName} • ${strings.versionLabel}",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )
            }
        }
    }

    if (showCenterSetupDialog) {
        CenterConnectionDialog(
            authViewModel = authViewModel,
            onDismiss = { showCenterSetupDialog = false }
        )
    }
}

@Composable
private fun CenterConnectionDialog(
    authViewModel: AuthViewModel,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    val prefs = authViewModel.prefs
    var webhookUrl by remember { mutableStateOf(prefs.driveWebhookUrl) }
    var secret by remember { mutableStateOf(prefs.driveSyncSecret) }
    var folderId by remember { mutableStateOf(prefs.driveRootFolderId) }
    var secretVisible by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.centerSetupTitle, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = webhookUrl,
                    onValueChange = {
                        webhookUrl = it.trim()
                        status = null
                    },
                    label = { Text(strings.webhookUrlLabel) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("setup_webhook_url_input")
                )
                OutlinedTextField(
                    value = secret,
                    onValueChange = {
                        secret = it.trim()
                        status = null
                    },
                    label = { Text(strings.syncSecretLabel) },
                    trailingIcon = {
                        IconButton(onClick = { secretVisible = !secretVisible }) {
                            Icon(
                                if (secretVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = null
                            )
                        }
                    },
                    visualTransformation = if (secretVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("setup_secret_input")
                )
                OutlinedTextField(
                    value = folderId,
                    onValueChange = { folderId = it.trim() },
                    label = { Text(strings.driveFolderIdOptional) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        testing = true
                        status = null
                        authViewModel.testCenterConnection(webhookUrl, secret, folderId) { res ->
                            testing = false
                            res.fold(
                                onSuccess = { msg -> status = true to msg },
                                onFailure = { err -> status = false to (err.message ?: "Connection failed.") }
                            )
                        }
                    },
                    enabled = !testing && webhookUrl.isNotBlank() && secret.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Filled.CloudDone, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (testing) strings.testingConnection else strings.testConnection)
                }
                status?.let { (ok, msg) ->
                    Surface(
                        color = if (ok) BhoomgaadiLightGreen else DangerLightRed,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = msg,
                            color = if (ok) BhoomgaadiDarkGreen else DangerRed,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    authViewModel.saveCenterConnection(webhookUrl, secret, folderId) { res ->
                        res.fold(
                            onSuccess = { onDismiss() },
                            onFailure = { err -> status = false to (err.message ?: "Invalid URL") }
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = BhoomgaadiDarkGreen)
            ) {
                Text(strings.saveCenterLink)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancel)
            }
        }
    )
}
