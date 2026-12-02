package com.example.aibutlerbrian.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun ChatScreen(modifier: Modifier = Modifier) {
    // This holds the text you are currently typing
    var textState by remember { mutableStateOf("") }
    
    // This holds the list of messages on the screen
    var messages by remember { mutableStateOf(listOf("Welcome to AI Butler Brian! How can I help you today?")) }

    Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
        // 1. The list of chat messages
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(messages) { message ->
                MessageBubble(text = message)
            }
        }

        // 2. The input field and send button at the bottom
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = textState,
                onValueChange = { textState = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Type a message...") }
            )
            Button(
                onClick = {
                    if (textState.isNotBlank()) {
                        messages = messages + textState
                        textState = ""
                    }
                }
            ) {
                Text("Send")
            }
        }
    }
}

// 3. The design for individual message bubbles
@Composable
fun MessageBubble(text: String) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.padding(4.dp)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(12.dp),
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}
