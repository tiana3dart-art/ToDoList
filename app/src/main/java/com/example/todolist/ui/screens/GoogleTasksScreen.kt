package com.example.todolist.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.todolist.viewmodel.TaskViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoogleTasksScreen(
    onNavigateBack: () -> Unit,
    onOpenBrowser: (String) -> Unit,
    onMessage: (String) -> Unit,
    viewModel: TaskViewModel
) {
    val hasBuiltInClient = remember { viewModel.hasBuiltInGoogleClient() }
    val saved = remember {
        if (hasBuiltInClient) "" to "" else viewModel.googleCredentials()
    }
    var clientId by remember { mutableStateOf(saved.first) }
    var clientSecret by remember { mutableStateOf(saved.second) }
    var signedIn by remember { mutableStateOf(viewModel.isGoogleTasksSignedIn()) }
    var busy by remember { mutableStateOf(false) }
    var showKeyFields by remember { mutableStateOf(!hasBuiltInClient) }

    val keysReady = hasBuiltInClient || (clientId.isNotBlank() && clientSecret.isNotBlank())

    fun saveKeysIfTyped() {
        if (clientId.isNotBlank() && clientSecret.isNotBlank()) {
            viewModel.saveGoogleCredentials(clientId, clientSecret)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Google Задачи и Напоминания") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Напоминания Google Календаря хранятся в Google Задачах, и Android их системе " +
                    "не отдаёт. Приложение читает их напрямую из вашего аккаунта Google.",
                style = MaterialTheme.typography.bodyMedium
            )

            Button(
                onClick = {
                    saveKeysIfTyped()
                    busy = true
                    viewModel.signInGoogleTasks(openBrowser = onOpenBrowser) { error ->
                        signedIn = error == null
                        onMessage(error ?: "Вход выполнен")
                        if (error == null) {
                            viewModel.syncGoogleTasks { text ->
                                busy = false
                                onMessage(text)
                            }
                        } else {
                            busy = false
                        }
                    }
                },
                enabled = !busy && keysReady,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (signedIn) "Войти заново" else "Войти в Google")
            }

            if (busy) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator()
                }
                Text(
                    text = "Ждём подтверждения в браузере. Если окно не открылось — нажмите " +
                        "«Войти в Google» ещё раз.",
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Text(
                text = if (signedIn) {
                    "Статус: подключено"
                } else {
                    "Статус: не подключено. Нажмите «Войти в Google» и выберите свой аккаунт."
                },
                style = MaterialTheme.typography.bodyMedium
            )

            Button(
                onClick = {
                    busy = true
                    viewModel.syncGoogleTasks { text ->
                        busy = false
                        onMessage(text)
                    }
                },
                enabled = !busy && signedIn,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Загрузить задачи и напоминания")
            }

            if (signedIn) {
                OutlinedButton(
                    onClick = {
                        viewModel.signOutGoogleTasks()
                        signedIn = false
                        onMessage("Вы вышли из аккаунта Google")
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Выйти из аккаунта")
                }
            }

            TextButton(onClick = { showKeyFields = !showKeyFields }) {
                Text(
                    if (showKeyFields) {
                        "Скрыть свои ключи"
                    } else {
                        "Ввести свои ключи Google (для продвинутых)"
                    }
                )
            }

            if (showKeyFields) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Как получить свой ключ", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "1. Откройте console.cloud.google.com и создайте проект.\n" +
                                "2. APIs & Services → Library → Google Tasks API → Enable.\n" +
                                "3. APIs & Services → OAuth consent screen: тип External, добавьте " +
                                "себя в Test users, затем нажмите Publish app (иначе токен живёт " +
                                "7 дней).\n" +
                                "4. Credentials → Create credentials → OAuth client ID → тип " +
                                "«Desktop app».\n" +
                                "5. Скопируйте Client ID и Client secret в поля ниже.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                OutlinedTextField(
                    value = clientId,
                    onValueChange = { clientId = it },
                    label = { Text("Client ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = clientSecret,
                    onValueChange = { clientSecret = it },
                    label = { Text("Client secret") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        viewModel.saveGoogleCredentials(clientId, clientSecret)
                        onMessage("Ключи сохранены")
                    },
                    enabled = clientId.isNotBlank() && clientSecret.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Сохранить ключи")
                }
            }

            Text(
                text = "Задачи из Google подтягиваются только в одну сторону: изменения в " +
                    "приложении не отправляются обратно в Google Задачи.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}