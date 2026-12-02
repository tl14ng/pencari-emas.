package com.example.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.i18n.LocalStrings
import com.example.data.network.TelegramConnectionState
import com.example.data.network.TelegramPayloadFormatter
import com.example.ui.theme.BullEmerald

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TelegramIntegrationCard(
    telegramToken: String,
    onTelegramTokenChange: (String) -> Unit,
    telegramChatId: String,
    onTelegramChatIdChange: (String) -> Unit,
    telegramAlertsEnabled: Boolean,
    configLoaded: Boolean,
    onToggleAlerts: (Boolean) -> Unit,
    connectionState: TelegramConnectionState,
    onVerifyAndTest: () -> Unit,
    onSaveTelegram: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    var tokenVisible by remember { mutableStateOf(false) }

    val tokenTrimmed = telegramToken.trim()
    val chatTrimmed = telegramChatId.trim()
    val tokenFormatInvalid = tokenTrimmed.isNotEmpty() && !TelegramPayloadFormatter.isValidBotTokenFormat(tokenTrimmed)
    val chatFormatInvalid = chatTrimmed.isNotEmpty() && !TelegramPayloadFormatter.isValidChatIdFormat(chatTrimmed)
    val hasFormatError = tokenFormatInvalid || chatFormatInvalid
    val isVerifying = connectionState is TelegramConnectionState.Verifying
    val canVerifyAndTest = !isVerifying && !hasFormatError && tokenTrimmed.isNotEmpty() && chatTrimmed.isNotEmpty()
    val canSave = !isVerifying && !hasFormatError

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
            .testTag("telegram_integration_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = strings.telegramSectionTitle,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = strings.telegramSectionTitle,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            TelegramStatusBanner(
                connectionState = connectionState,
                telegramAlertsEnabled = telegramAlertsEnabled,
                hasCredentials = tokenTrimmed.isNotEmpty() && chatTrimmed.isNotEmpty()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.telegramToggleLabel,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                Switch(
                    checked = telegramAlertsEnabled,
                    enabled = configLoaded,
                    onCheckedChange = onToggleAlerts,
                    modifier = Modifier.testTag("telegram_alerts_switch")
                )
            }

            Text(
                text = strings.telegramSetupHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TelegramEventTag(strings.telegramEventsExecPill)
                TelegramEventTag(strings.telegramEventsRiskPill)
            }

            OutlinedTextField(
                value = telegramToken,
                onValueChange = { onTelegramTokenChange(it.take(128)) },
                label = { Text(strings.telegramTokenLabel) },
                placeholder = { Text("1234567890:AAH...") },
                visualTransformation = if (tokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(
                        onClick = { tokenVisible = !tokenVisible },
                        modifier = Modifier.testTag("telegram_token_visibility_toggle")
                    ) {
                        Icon(
                            imageVector = if (tokenVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = strings.telegramTokenLabel
                        )
                    }
                },
                isError = tokenFormatInvalid,
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("telegram_token_input")
            )

            OutlinedTextField(
                value = telegramChatId,
                onValueChange = { onTelegramChatIdChange(it.take(64)) },
                label = { Text(strings.telegramChatIdLabel) },
                placeholder = { Text("-1001234567890") },
                isError = chatFormatInvalid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("telegram_chat_id_input")
            )

            if (hasFormatError) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("telegram_format_error_banner")
                ) {
                    Text(
                        text = strings.telegramInvalidFormatError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onVerifyAndTest,
                    enabled = canVerifyAndTest,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("test_telegram_button")
                ) {
                    if (isVerifying) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(Modifier.size(8.dp))
                    Text(strings.testTelegramBtn, textAlign = TextAlign.Center)
                }

                Button(
                    onClick = onSaveTelegram,
                    enabled = canSave,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("save_telegram_button")
                ) {
                    Text(strings.saveTelegramBtn, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun TelegramStatusBanner(
    connectionState: TelegramConnectionState,
    telegramAlertsEnabled: Boolean,
    hasCredentials: Boolean
) {
    val strings = LocalStrings.current
    val (bgColor, contentColor, labelText, icon) = when (connectionState) {
        is TelegramConnectionState.Verified -> Quadruple(
            BullEmerald.copy(alpha = 0.14f),
            BullEmerald,
            "${strings.telegramVerifiedStatusPrefix}: @${connectionState.botInfo.username}",
            Icons.Rounded.CheckCircle
        )
        is TelegramConnectionState.Error -> Quadruple(
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
            MaterialTheme.colorScheme.error,
            connectionState.message,
            Icons.Rounded.ErrorOutline
        )
        is TelegramConnectionState.Verifying -> Quadruple(
            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
            MaterialTheme.colorScheme.primary,
            strings.telegramVerifyingStatus,
            Icons.Rounded.NotificationsActive
        )
        TelegramConnectionState.Idle -> when {
            !telegramAlertsEnabled -> Quadruple(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                MaterialTheme.colorScheme.onSurfaceVariant,
                strings.telegramDisabledStatus,
                Icons.Rounded.NotificationsActive
            )
            hasCredentials -> Quadruple(
                BullEmerald.copy(alpha = 0.12f),
                BullEmerald,
                strings.telegramConfiguredStatus,
                Icons.Rounded.CheckCircle
            )
            else -> Quadruple(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                MaterialTheme.colorScheme.onSurfaceVariant,
                strings.telegramUnconfiguredStatus,
                Icons.Rounded.NotificationsActive
            )
        }
    }

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("telegram_status_banner")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = labelText,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TelegramEventTag(label: String) {
    Surface(
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)
