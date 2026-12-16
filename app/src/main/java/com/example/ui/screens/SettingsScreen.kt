package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.preferences.SolarCredentials
import com.example.ui.theme.SolarEmerald
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
  credentials: SolarCredentials,
  hasBuildConfigSecrets: Boolean,
  onSaveCredentials: (SolarCredentials) -> Unit,
  onLoadSecrets: () -> Unit,
  onClearHistory: () -> Unit,
  onNavigateBack: () -> Unit,
  showBackButton: Boolean,
  modifier: Modifier = Modifier,
) {
  var hyxiUsername by remember(credentials.hyxiUsername) { mutableStateOf(credentials.hyxiUsername) }
  var hyxiPassword by remember(credentials.hyxiPassword) { mutableStateOf(credentials.hyxiPassword) }

  var hoymilesUsername by remember(credentials.hoymilesUsername) { mutableStateOf(credentials.hoymilesUsername) }
  var hoymilesPassword by remember(credentials.hoymilesPassword) { mutableStateOf(credentials.hoymilesPassword) }
  var hoymilesStationId by remember(credentials.hoymilesStationId) { mutableStateOf(credentials.hoymilesStationId) }

  var showHyxiPassword by remember { mutableStateOf(false) }
  var showHoymilesPassword by remember { mutableStateOf(false) }
  var showClearDialog by remember { mutableStateOf(false) }

  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val focusManager = LocalFocusManager.current
  val keyboardController = LocalSoftwareKeyboardController.current

  val savedMsg = stringResource(R.string.settings_saved_message)
  val clearedMsg = stringResource(R.string.history_cleared_message)

  val submitCredentials: (Boolean) -> Unit = { goToDashboard ->
    keyboardController?.hide()
    focusManager.clearFocus()
    onSaveCredentials(
      SolarCredentials(
        hyxiBaseUrl = credentials.hyxiBaseUrl,
        hyxiUsername = hyxiUsername,
        hyxiPassword = hyxiPassword,
        hyxiNodeCode = credentials.hyxiNodeCode.ifBlank { SolarCredentials.DEFAULT_HYXI_NODE_CODE },
        hoymilesUsername = hoymilesUsername,
        hoymilesPassword = hoymilesPassword,
        hoymilesStationId = hoymilesStationId,
      ),
    )
    if (goToDashboard) {
      onNavigateBack()
    } else {
      scope.launch { snackbarHostState.showSnackbar(savedMsg) }
    }
  }

  val hyxiDraftReady = hyxiUsername.isNotBlank() && hyxiPassword.isNotBlank()
  val hoymilesDraftReady =
    hoymilesUsername.isNotBlank() &&
      hoymilesPassword.isNotBlank() &&
      hoymilesStationId.trim().toLongOrNull() != null

  Box(modifier = modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
    Column(modifier = Modifier.widthIn(max = 640.dp).fillMaxSize()) {
      // Fixed Top Header with always-visible Save button
      Surface(
        color = MaterialTheme.colorScheme.background,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.weight(1f),
          ) {
            if (showBackButton) {
              IconButton(
                onClick = onNavigateBack,
                modifier =
                  Modifier.minimumInteractiveComponentSize().testTag("settings_back_button"),
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                  contentDescription = stringResource(R.string.cd_back_icon),
                )
              }
            }
            Text(
              text = stringResource(R.string.settings_title),
              style = MaterialTheme.typography.titleLarge,
              color = MaterialTheme.colorScheme.onBackground,
            )
          }

          TextButton(
            onClick = { submitCredentials(true) },
            modifier = Modifier.minimumInteractiveComponentSize().testTag("top_save_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Check,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.size(4.dp))
            Text(text = "Salvar")
          }
        }
      }

      HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

      // Smooth LazyColumn form
      LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth().testTag("settings_scroll_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        item(key = "security_notice") {
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.padding(14.dp),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
              )
              Text(
                text = stringResource(R.string.settings_security_notice),
                style = MaterialTheme.typography.bodyMedium,
              )
            }
          }

          if (hasBuildConfigSecrets) {
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
              onClick = {
                onLoadSecrets()
                onNavigateBack()
              },
              modifier =
                Modifier.fillMaxWidth()
                  .minimumInteractiveComponentSize()
                  .testTag("load_secrets_button"),
            ) {
              Text(text = "Carregar credenciais dos Secrets (.env) e testar")
            }
          }
        }

        item(key = "hoymiles_card") {
          Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors =
              CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
              ),
          ) {
            Column(
              modifier = Modifier.padding(18.dp),
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = stringResource(R.string.section_hoymiles_title),
                  style = MaterialTheme.typography.titleLarge,
                  color = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.weight(1f),
                )
                StatusBadge(
                  text = if (hoymilesDraftReady) "Pronto" else "Opcional",
                  isReady = hoymilesDraftReady,
                )
              }

              OutlinedTextField(
                value = hoymilesUsername,
                onValueChange = { hoymilesUsername = it },
                label = { Text(stringResource(R.string.field_hoymiles_user)) },
                singleLine = true,
                keyboardOptions =
                  KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Next,
                  ),
                keyboardActions =
                  KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                modifier = Modifier.fillMaxWidth().testTag("hoymiles_user_input"),
              )

              OutlinedTextField(
                value = hoymilesPassword,
                onValueChange = { hoymilesPassword = it },
                label = { Text(stringResource(R.string.field_hoymiles_password)) },
                singleLine = true,
                visualTransformation =
                  if (showHoymilesPassword) VisualTransformation.None
                  else PasswordVisualTransformation(),
                keyboardOptions =
                  KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Next,
                  ),
                keyboardActions =
                  KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                trailingIcon = {
                  IconButton(
                    onClick = { showHoymilesPassword = !showHoymilesPassword },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                  ) {
                    Icon(
                      imageVector =
                        if (showHoymilesPassword) Icons.Outlined.VisibilityOff
                        else Icons.Outlined.Visibility,
                      contentDescription = stringResource(R.string.cd_toggle_password),
                    )
                  }
                },
                modifier = Modifier.fillMaxWidth().testTag("hoymiles_password_input"),
              )

              OutlinedTextField(
                value = hoymilesStationId,
                onValueChange = { hoymilesStationId = it.filter { ch -> ch.isDigit() } },
                label = { Text(stringResource(R.string.field_hoymiles_sid)) },
                singleLine = true,
                keyboardOptions =
                  KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Next,
                  ),
                keyboardActions =
                  KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                modifier = Modifier.fillMaxWidth().testTag("hoymiles_sid_input"),
              )
            }
          }
        }

        item(key = "hyxi_card") {
          Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors =
              CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
              ),
          ) {
            Column(
              modifier = Modifier.padding(18.dp),
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = stringResource(R.string.section_hyxi_title),
                  style = MaterialTheme.typography.titleLarge,
                  color = MaterialTheme.colorScheme.secondary,
                  modifier = Modifier.weight(1f),
                )
                StatusBadge(
                  text = if (hyxiDraftReady) "Pronto" else "Opcional",
                  isReady = hyxiDraftReady,
                )
              }

              OutlinedTextField(
                value = hyxiUsername,
                onValueChange = { hyxiUsername = it },
                label = { Text(stringResource(R.string.field_hyxi_username)) },
                singleLine = true,
                keyboardOptions =
                  KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Next,
                  ),
                keyboardActions =
                  KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
                modifier = Modifier.fillMaxWidth().testTag("hyxi_username_input"),
              )

              OutlinedTextField(
                value = hyxiPassword,
                onValueChange = { hyxiPassword = it },
                label = { Text(stringResource(R.string.field_hyxi_password)) },
                singleLine = true,
                visualTransformation =
                  if (showHyxiPassword) VisualTransformation.None
                  else PasswordVisualTransformation(),
                keyboardOptions =
                  KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                  ),
                keyboardActions =
                  KeyboardActions(
                    onDone = {
                      keyboardController?.hide()
                      focusManager.clearFocus()
                    },
                  ),
                trailingIcon = {
                  IconButton(
                    onClick = { showHyxiPassword = !showHyxiPassword },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                  ) {
                    Icon(
                      imageVector =
                        if (showHyxiPassword) Icons.Outlined.VisibilityOff
                        else Icons.Outlined.Visibility,
                      contentDescription = stringResource(R.string.cd_toggle_password),
                    )
                  }
                },
                modifier = Modifier.fillMaxWidth().testTag("hyxi_password_input"),
              )
            }
          }
        }

        item(key = "clear_history") {
          OutlinedButton(
            onClick = { showClearDialog = true },
            modifier =
              Modifier.fillMaxWidth()
                .height(48.dp)
                .minimumInteractiveComponentSize()
                .testTag("clear_history_button"),
          ) {
            Icon(imageVector = Icons.Outlined.DeleteOutline, contentDescription = null)
            Spacer(modifier = Modifier.size(8.dp))
            Text(text = stringResource(R.string.clear_history_button))
          }
        }
      }

      // Sticky Bottom Action Bar: Save is ALWAYS visible without scrolling
      Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
          Button(
            onClick = { submitCredentials(true) },
            modifier =
              Modifier.fillMaxWidth()
                .height(52.dp)
                .minimumInteractiveComponentSize()
                .testTag("save_settings_button"),
          ) {
            Icon(imageVector = Icons.Rounded.Save, contentDescription = null)
            Spacer(modifier = Modifier.size(8.dp))
            Text(text = stringResource(R.string.save_settings_button))
          }
        }
      }
    }

    SnackbarHost(
      hostState = snackbarHostState,
      modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 84.dp, start = 16.dp, end = 16.dp),
    )
  }

  if (showClearDialog) {
    AlertDialog(
      onDismissRequest = { showClearDialog = false },
      title = { Text("Limpar histórico local?") },
      text = {
        Text(
          "Todas as leituras armazenadas no banco SQLite (Room) serão removidas deste aparelho."
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            showClearDialog = false
            onClearHistory()
            scope.launch { snackbarHostState.showSnackbar(clearedMsg) }
          },
          modifier = Modifier.testTag("confirm_clear_history_button"),
        ) {
          Text("Limpar")
        }
      },
      dismissButton = {
        TextButton(onClick = { showClearDialog = false }) { Text("Cancelar") }
      },
    )
  }
}

@Composable
private fun StatusBadge(text: String, isReady: Boolean) {
  Surface(
    shape = MaterialTheme.shapes.small,
    color =
      if (isReady) SolarEmerald.copy(alpha = 0.18f)
      else MaterialTheme.colorScheme.surfaceContainerHighest,
    contentColor =
      if (isReady) SolarEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelMedium,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
    )
  }
}
