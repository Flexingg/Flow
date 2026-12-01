package com.flow.todo.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flow.todo.launcher.LauncherAccess
import com.flow.todo.ui.components.FluidInsetCard
import com.flow.todo.ui.components.FluidStretchySwitch
import com.flow.todo.ui.theme.FluidSpacing
import com.flow.todo.ui.theme.FluidTheme

/**
 * Launchers that asked to show Flow's tasks and today's events in their widgets (Omalauncher's
 * `android.app("com.flow.randall")`), each with a switch. None may read anything until it's switched on here.
 */
@Composable
fun LaunchersSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val access = remember { LauncherAccess.get(context) }
    val launchers by access.apps.collectAsState()

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "LAUNCHERS",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
            color = FluidTheme.colors.textTertiary,
            modifier = Modifier.align(Alignment.Start)
        )

        Spacer(modifier = Modifier.height(FluidSpacing.xs))

        FluidInsetCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = if (launchers.isEmpty()) {
                    "Launchers like Omalauncher can show your tasks and today's events in their widgets. One that asks shows up here; nothing is shared until you turn it on."
                } else {
                    "These launchers asked to show your tasks and today's events in their widgets."
                },
                fontSize = 13.sp,
                color = FluidTheme.colors.textSecondary
            )
            launchers.forEach { app ->
                HorizontalDivider(
                    thickness = 1.dp,
                    color = FluidTheme.colors.divider,
                    modifier = Modifier.padding(vertical = FluidSpacing.md)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = FluidSpacing.md)) {
                        Text(
                            text = app.label,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = FluidTheme.colors.textPrimary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (app.allowed) "Can read your tasks and today's events" else "Asked to read your tasks",
                            fontSize = 13.sp,
                            color = FluidTheme.colors.textSecondary
                        )
                    }
                    FluidStretchySwitch(
                        checked = app.allowed,
                        onCheckedChange = { checked -> access.setAllowed(app.pkg, checked) }
                    )
                }
            }
        }
    }
}
