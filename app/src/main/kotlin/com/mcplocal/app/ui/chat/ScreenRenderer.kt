package com.mcplocal.app.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.mcplocal.app.screens.Screen
import com.mcplocal.app.screens.ScreenComponent
import com.mcplocal.app.ui.components.AppCard
import com.mcplocal.app.ui.components.SecondaryButton
import com.mcplocal.app.ui.theme.AppSpacing

/**
 * Renders a model-generated [Screen] as native components inside a neutral
 * card. Blocks appear together — a generated screen is content, not a show.
 */
@Composable
fun ScreenRenderer(screen: Screen, onChoiceSelected: (String) -> Unit) {
    AppCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(AppSpacing.md), verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
            Text(screen.title, style = MaterialTheme.typography.titleMedium)
            screen.components.forEach { component ->
                when (component) {
                    is ScreenComponent.Card -> CardBlock(component)
                    is ScreenComponent.Stat -> StatBlock(component)
                    is ScreenComponent.ListBlock -> ListBlockView(component)
                    is ScreenComponent.Choice -> ChoiceBlock(component, onChoiceSelected)
                }
            }
        }
    }
}

@Composable
private fun CardBlock(card: ScreenComponent.Card) {
    AppCard(modifier = Modifier.fillMaxWidth(), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(AppSpacing.md)) {
            Text(card.title, style = MaterialTheme.typography.titleSmall)
            Text(
                card.body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = AppSpacing.xs),
            )
        }
    }
}

@Composable
private fun StatBlock(stat: ScreenComponent.Stat) {
    Column {
        Text(stat.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stat.value, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun ListBlockView(list: ScreenComponent.ListBlock) {
    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        list.items.forEach { item ->
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    Modifier
                        .padding(top = 9.dp)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant),
                )
                Text(item, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = AppSpacing.sm))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoiceBlock(choice: ScreenComponent.Choice, onChoiceSelected: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text(choice.prompt, style = MaterialTheme.typography.bodyMedium)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
            choice.buttons.forEach { label ->
                SecondaryButton(text = label, onClick = { onChoiceSelected(label) }, modifier = Modifier)
            }
        }
    }
}
