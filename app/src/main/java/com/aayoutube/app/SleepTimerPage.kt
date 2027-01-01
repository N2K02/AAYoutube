package com.aayoutube.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.n2k02.theme.N2K02DashboardPanel
import dev.n2k02.theme.N2K02DashboardStatusChip
import dev.n2k02.theme.N2K02DashboardTone

@Composable
fun SleepTimerPage() {
    val context = LocalContext.current
    var hours by rememberSaveable { mutableStateOf(SleepTimerSettings.loadHours(context)) }
    var amount by rememberSaveable {
        mutableStateOf(SleepTimerSettings.loadAmount(context, hours).toString())
    }
    val remaining by SleepTimer.remaining.collectAsState()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { source, _ ->
            SleepTimer.setWatched(source.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            SleepTimer.setWatched(false)
        }
    }
    val duration = SleepTimerPolicy.durationMillis(amount.toLongOrNull() ?: 0L, hours)
    // Persist valid edits, including plus/minus and unit selection, without starting playback.
    LaunchedEffect(amount, hours) {
        val selected = amount.toLongOrNull() ?: return@LaunchedEffect
        SleepTimerSettings.saveSelection(context, selected, hours)
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        N2K02DashboardPanel(Modifier.fillMaxWidth()) {
            Text("Automatically quit AAYouTube when the countdown ends, stopping playback and releasing app resources. Works while the app is in the background or on Android Auto as long as the app process is running.")
            Text("Duration", style = MaterialTheme.typography.titleMedium)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                val current = amount.toLongOrNull()
                val minimum = 1L
                val maximum = if (hours) 24L else SleepTimerPolicy.MAX_MINUTES
                FilledTonalIconButton(
                    onClick = { amount = SleepTimerPolicy.adjustAmount(current, -1, hours).toString() },
                    enabled = current == null || current > minimum,
                ) { Icon(Icons.Filled.Remove, contentDescription = "Decrease duration") }
                OutlinedTextField(
                    value = amount,
                    onValueChange = { value ->
                        if (value.length <= 5 && value.all(Char::isDigit)) amount = value
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.weight(1f),
                    isError = duration == null,
                )
                FilledTonalIconButton(
                    onClick = { amount = SleepTimerPolicy.adjustAmount(current, 1, hours).toString() },
                    enabled = current == null || current < maximum,
                ) { Icon(Icons.Filled.Add, contentDescription = "Increase duration") }
            }
            Text(
                "1 to 1,440 minutes or 1 to 24 hours",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf("Minutes", "Hours").forEachIndexed { index, label ->
                    SegmentedButton(
                        selected = hours == (index == 1),
                        onClick = {
                            val selectedHours = index == 1
                            if (hours != selectedHours) {
                                val current = amount.toLongOrNull()
                                val nextAmount = current?.coerceIn(
                                    1L, if (selectedHours) 24L else SleepTimerPolicy.MAX_MINUTES
                                ) ?: if (selectedHours) 1L else SleepTimerPolicy.DEFAULT_MINUTES
                                hours = selectedHours
                                amount = nextAmount.toString()
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(index, 2),
                        label = { Text(label) },
                    )
                }
            }
            Button(
                onClick = { SleepTimer.start(amount.toLongOrNull() ?: 0L, hours) },
                enabled = duration != null,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (remaining == null) "Start timer" else "Restart timer") }
        }
        N2K02DashboardPanel(Modifier.fillMaxWidth()) {
            if (remaining != null) {
                Text("Time remaining", style = MaterialTheme.typography.titleMedium)
                Text(SleepTimerPolicy.formatRemaining(remaining!!), style = MaterialTheme.typography.headlineLarge)
                OutlinedButton(onClick = { SleepTimer.cancel() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Cancel timer")
                }
            } else {
                N2K02DashboardStatusChip("No active sleep timer", N2K02DashboardTone.NEUTRAL)
            }
            Text("When time expires, AAYouTube quits and stops video, music and its background services. Changing the duration and starting again replaces the countdown.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
