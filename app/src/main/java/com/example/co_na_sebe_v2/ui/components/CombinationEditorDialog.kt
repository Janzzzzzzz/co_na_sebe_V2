package com.example.co_na_sebe_v2.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.co_na_sebe_v2.domain.model.CityCombination
import com.example.co_na_sebe_v2.domain.model.DayOfWeekUtil
import com.example.co_na_sebe_v2.domain.model.WeatherLocation
import kotlinx.coroutines.delay
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CombinationEditorDialog(
    existing: CityCombination?,
    recentLocations: List<WeatherLocation>,
    onSearchLocations: suspend (String) -> List<WeatherLocation>,
    onDismiss: () -> Unit,
    onSave: (CityCombination) -> Unit,
) {
    var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
    var primaryCity by remember(existing) { mutableStateOf(existing?.primaryCity) }
    var secondaryCity by remember(existing) { mutableStateOf(existing?.secondaryCity) }
    var selectedDays by remember(existing) {
        mutableStateOf(existing?.weekdays ?: DayOfWeekUtil.WORKDAYS)
    }
    var isRecurringCommute by remember(existing) {
        mutableStateOf(existing?.isRecurringCommute ?: false)
    }
    var commuteStartHour by remember(existing) {
        mutableIntStateOf(
            existing?.normalizedCommuteStartHour ?: CityCombination.DEFAULT_COMMUTE_START_HOUR,
        )
    }
    var commuteEndHour by remember(existing) {
        mutableIntStateOf(
            existing?.normalizedCommuteEndHour ?: CityCombination.DEFAULT_COMMUTE_END_HOUR,
        )
    }

    // 0 = none, 1 = picking primary, 2 = picking secondary
    var pickingSlot by remember { mutableIntStateOf(0) }
    var slotQuery by remember { mutableStateOf("") }
    var slotResults by remember { mutableStateOf<List<WeatherLocation>>(emptyList()) }
    var isSlotSearching by remember { mutableStateOf(false) }

    LaunchedEffect(pickingSlot, slotQuery) {
        if (pickingSlot == 0) {
            slotResults = emptyList()
            isSlotSearching = false
            return@LaunchedEffect
        }
        val trimmed = slotQuery.trim()
        if (trimmed.length < 2) {
            slotResults = emptyList()
            isSlotSearching = false
            return@LaunchedEffect
        }
        isSlotSearching = true
        delay(280L)
        slotResults = onSearchLocations(trimmed)
        isSlotSearching = false
    }

    val canSave = primaryCity != null && secondaryCity != null

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (existing == null) "New city combination" else "Edit combination",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }

                Spacer(Modifier.height(10.dp))

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Label (optional)") },
                    placeholder = { Text("e.g. Work commute") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(14.dp))

                CitySlotButton(
                    slotLabel = "City 1",
                    location = primaryCity,
                    isActive = pickingSlot == 1,
                    onClick = {
                        pickingSlot = if (pickingSlot == 1) 0 else 1
                        slotQuery = ""
                    },
                )

                Spacer(Modifier.height(8.dp))

                CitySlotButton(
                    slotLabel = "City 2",
                    location = secondaryCity,
                    isActive = pickingSlot == 2,
                    onClick = {
                        pickingSlot = if (pickingSlot == 2) 0 else 2
                        slotQuery = ""
                    },
                )

                if (pickingSlot != 0) {
                    Spacer(Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            OutlinedTextField(
                                value = slotQuery,
                                onValueChange = { slotQuery = it },
                                placeholder = { Text("Search city ${pickingSlot} worldwide…") },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                },
                                trailingIcon = {
                                    if (isSlotSearching) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                        )
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )

                            val displayList = if (slotQuery.trim().length >= 2) slotResults else recentLocations
                            if (displayList.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 180.dp)
                                        .verticalScroll(rememberScrollState()),
                                ) {
                                    displayList.take(6).forEachIndexed { idx, loc ->
                                        if (idx > 0) {
                                            HorizontalDivider(
                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                            )
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    if (pickingSlot == 1) primaryCity = loc else secondaryCity = loc
                                                    pickingSlot = 0
                                                    slotQuery = ""
                                                }
                                                .padding(vertical = 10.dp, horizontal = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                Icons.Rounded.Place,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Column {
                                                Text(
                                                    text = loc.name,
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (loc.subtitle.isNotBlank()) {
                                                    Text(
                                                        text = loc.subtitle,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))

                Text(
                    text = "Auto-activate on weekdays",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    DayOfWeekUtil.ALL_DAYS.forEach { day ->
                        val isSelected = day in selectedDays
                        Surface(
                            shape = CircleShape,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .clickable {
                                    selectedDays = if (isSelected) selectedDays - day else selectedDays + day
                                },
                        ) {
                            Column(
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = DayOfWeekUtil.singleLetter(day),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = selectedDays == DayOfWeekUtil.WORKDAYS,
                        onClick = { selectedDays = DayOfWeekUtil.WORKDAYS },
                        label = { Text("Mon–Fri") },
                    )
                    FilterChip(
                        selected = selectedDays == DayOfWeekUtil.WEEKEND,
                        onClick = { selectedDays = DayOfWeekUtil.WEEKEND },
                        label = { Text("Weekend") },
                    )
                    FilterChip(
                        selected = selectedDays.isEmpty(),
                        onClick = { selectedDays = emptySet() },
                        label = { Text("Manual") },
                    )
                }

                Spacer(Modifier.height(16.dp))

                // Recurring daily commute fixed time-window card
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Recurring daily commute",
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.Medium,
                                        ),
                                    )
                                    Text(
                                        text = if (isRecurringCommute) {
                                            "Fixed ${CityCombination.formatCommuteHourRange(commuteStartHour, commuteEndHour)} · rolls to tomorrow after end"
                                        } else {
                                            "Lock a fixed daily window (e.g. 08:00–18:00)"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = isRecurringCommute,
                                onCheckedChange = { isRecurringCommute = it },
                            )
                        }

                        if (isRecurringCommute) {
                            Spacer(Modifier.height(12.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                HourStepperField(
                                    label = "Start",
                                    hour = commuteStartHour,
                                    minHour = CityCombination.MIN_COMMUTE_START_HOUR,
                                    maxHour = CityCombination.MAX_COMMUTE_START_HOUR,
                                    onHourChange = { nextStart ->
                                        commuteStartHour = nextStart
                                        if (commuteEndHour <= nextStart) {
                                            commuteEndHour = (nextStart + 1)
                                                .coerceAtMost(CityCombination.MAX_COMMUTE_END_HOUR)
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                HourStepperField(
                                    label = "End",
                                    hour = commuteEndHour,
                                    minHour = (commuteStartHour + 1)
                                        .coerceAtLeast(CityCombination.MIN_COMMUTE_END_HOUR),
                                    maxHour = CityCombination.MAX_COMMUTE_END_HOUR,
                                    onHourChange = { nextEnd ->
                                        commuteEndHour = nextEnd.coerceIn(
                                            commuteStartHour + 1,
                                            CityCombination.MAX_COMMUTE_END_HOUR,
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            Spacer(Modifier.height(8.dp))

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(
                                    7 to 16,
                                    8 to 18,
                                    9 to 17,
                                ).forEach { (presetStart, presetEnd) ->
                                    FilterChip(
                                        selected = commuteStartHour == presetStart &&
                                            commuteEndHour == presetEnd,
                                        onClick = {
                                            commuteStartHour = presetStart
                                            commuteEndHour = presetEnd
                                        },
                                        label = {
                                            Text(
                                                CityCombination.formatCommuteHourRange(
                                                    presetStart,
                                                    presetEnd,
                                                ),
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = canSave,
                        onClick = {
                            val p = primaryCity ?: return@Button
                            val s = secondaryCity ?: return@Button
                            val resolvedName = name.trim().ifBlank { "${p.name} + ${s.name}" }
                            val safeStart = commuteStartHour.coerceIn(
                                CityCombination.MIN_COMMUTE_START_HOUR,
                                CityCombination.MAX_COMMUTE_START_HOUR,
                            )
                            val safeEnd = commuteEndHour.coerceIn(
                                safeStart + 1,
                                CityCombination.MAX_COMMUTE_END_HOUR,
                            )
                            onSave(
                                CityCombination(
                                    id = existing?.id ?: UUID.randomUUID().toString(),
                                    name = resolvedName,
                                    primaryCity = p,
                                    secondaryCity = s,
                                    weekdays = selectedDays,
                                    isRecurringCommute = isRecurringCommute,
                                    commuteStartHour = safeStart,
                                    commuteEndHour = safeEnd,
                                ),
                            )
                        },
                    ) {
                        Text("Save")
                    }
                }
            }
        }
    }
}

@Composable
private fun HourStepperField(
    label: String,
    hour: Int,
    minHour: Int,
    maxHour: Int,
    onHourChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = { if (hour > minHour) onHourChange(hour - 1) },
                    enabled = hour > minHour,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "Decrease $label hour",
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = CityCombination.formatHourOfDay(hour),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                IconButton(
                    onClick = { if (hour < maxHour) onHourChange(hour + 1) },
                    enabled = hour < maxHour,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Increase $label hour",
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CitySlotButton(
    slotLabel: String,
    location: WeatherLocation?,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (isActive) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = if (isActive) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = slotLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = location?.let { "${it.name}${if (it.country.isNotBlank()) ", ${it.country}" else ""}" }
                        ?: "Tap to choose city",
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (location != null) FontWeight.Medium else FontWeight.Normal,
                    ),
                    color = if (location != null) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = "Pick $slotLabel",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
