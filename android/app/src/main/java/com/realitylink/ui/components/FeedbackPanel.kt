package com.realitylink.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

enum class FeedbackTone {
    Error,
    Info,
    Success,
}

@Composable
fun FeedbackPanel(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    tone: FeedbackTone = FeedbackTone.Info,
    actions: @Composable (() -> Unit)? = null,
) {
    val containerColor = when (tone) {
        FeedbackTone.Error -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
        FeedbackTone.Info -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        FeedbackTone.Success -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    }
    val contentColor = when (tone) {
        FeedbackTone.Error -> MaterialTheme.colorScheme.onErrorContainer
        FeedbackTone.Info -> MaterialTheme.colorScheme.onSecondaryContainer
        FeedbackTone.Success -> MaterialTheme.colorScheme.onPrimaryContainer
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor,
            )
            if (actions != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    actions()
                }
            }
        }
    }
}