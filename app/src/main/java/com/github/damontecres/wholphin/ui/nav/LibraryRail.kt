// Jukefin, 2026-12-21. GPL-2.0. See CHANGES.md.
package com.github.damontecres.wholphin.ui.nav

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.tv.material3.DrawerState
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.NavigationDrawerScope
import androidx.tv.material3.ProvideTextStyle

internal val RailRest = 64.dp
internal val RailOpen = 224.dp
internal val RailGlyph = 24.dp

// DestinationContent already accounts for the rail's offset and the backdrop scrim.
@Composable
internal fun LibraryRail(
    drawerState: DrawerState,
    modifier: Modifier,
    drawerContent: @Composable NavigationDrawerScope.(DrawerValue) -> Unit,
    content: @Composable () -> Unit,
) {
    val open = drawerState.isOpen
    val width by animateDpAsState(
        targetValue = if (open) RailOpen else RailRest,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "Library rail width",
    )
    val rail = remember(open) {
        object : NavigationDrawerScope {
            override val hasFocus = open
        }
    }
    Box(modifier) {
        content()
        Box(
            Modifier
                .width(width)
                .fillMaxHeight()
                .clipToBounds()
                .onFocusChanged { state ->
                    if (state.hasFocus != drawerState.isOpen) {
                        drawerState.setValue(if (state.hasFocus) DrawerValue.Open else DrawerValue.Closed)
                    }
                }.focusGroup(),
        ) {
            drawerContent(rail, drawerState.currentValue)
        }
    }
}

@Composable
internal fun NavigationDrawerScope.RailEntry(
    modifier: Modifier,
    spokenLabel: String,
    onClick: () -> Unit,
    interactionSource: MutableInteractionSource,
    leadingContent: @Composable () -> Unit,
    supportingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    containerColor: Color = Color.Unspecified,
    label: @Composable () -> Unit,
) {
    val focused by interactionSource.collectIsFocusedAsState()
    val palette = MaterialTheme.colorScheme
    val fill = when {
        focused -> palette.inverseSurface
        containerColor.isSpecified -> containerColor
        else -> Color.Transparent
    }
    val ink = if (focused) palette.inverseOnSurface else palette.onSurface
    CompositionLocalProvider(LocalContentColor provides ink) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier
                .width(if (hasFocus) RailOpen else RailRest)
                .height(if (supportingContent != null) 64.dp else 56.dp)
                .background(fill, RoundedCornerShape(8.dp))
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = onClick,
                ).padding(start = 20.dp, end = 12.dp),
        ) {
            // Keep the action on the row. An invisible Text node is not announced on TV.
            val collapsed = !hasFocus
            val icon = Modifier.size(RailGlyph).clearAndSetSemantics {
                if (collapsed) contentDescription = spokenLabel
            }
            Box(icon, contentAlignment = Alignment.Center) { leadingContent() }
            if (hasFocus) {
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    ProvideTextStyle(MaterialTheme.typography.titleMedium) { label() }
                    if (supportingContent != null) {
                        ProvideTextStyle(MaterialTheme.typography.bodySmall) { supportingContent() }
                    }
                }
                trailingContent?.invoke()
            }
        }
    }
}
