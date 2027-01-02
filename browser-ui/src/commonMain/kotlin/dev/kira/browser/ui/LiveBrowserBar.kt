package dev.kira.browser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LiveBarShape = RoundedCornerShape(14.dp)
private val LivePillShape = RoundedCornerShape(999.dp)

enum class LiveBrowserStatusUi {
    LOADING,
    BROWSING,
    WAITING_APPROVAL,
    USER_CONTROL,
    ERROR,
}

@Immutable
data class LiveBrowserBarUi(
    val url: String,
    val domain: String,
    val title: String,
    val status: LiveBrowserStatusUi = LiveBrowserStatusUi.BROWSING,
    val userHasControl: Boolean = false,
    val sheetOpen: Boolean = false,
    val incognito: Boolean = false,
    val isDaemonTarget: Boolean = false,
    val daemonLabel: String? = null,
    val canSyncToWorkspace: Boolean = false,
    val syncingToWorkspace: Boolean = false,
    val syncStatusMessage: String? = null,
    val takeoverConnecting: Boolean = false,
    val takeoverUnavailable: Boolean = false,
)

/**
 * Standalone slim live browser pill bar docked above a chat composer while an on-device or
 * remote server browser session is active.
 */
@Composable
fun LiveBrowserBar(
    session: LiveBrowserBarUi,
    onTakeControl: () -> Unit,
    onReturnControl: () -> Unit,
    onClose: () -> Unit,
    onSyncToWorkspace: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    colors: BrowserUiColors = DefaultBrowserUiColors,
    strings: BrowserUiStrings = DefaultBrowserUiStrings,
) {
    val (statusText, dotColor) = when {
        session.userHasControl || session.status == LiveBrowserStatusUi.USER_CONTROL ->
            strings.statusUserControl to colors.success
        session.status == LiveBrowserStatusUi.WAITING_APPROVAL ->
            strings.statusWaitingApproval to colors.warning
        session.status == LiveBrowserStatusUi.ERROR ->
            strings.statusError to colors.danger
        session.status == LiveBrowserStatusUi.LOADING ->
            strings.statusLoading to colors.onSurfaceVariant
        else ->
            strings.statusBrowsing to colors.primary
    }
    val headline = remember(
        session.takeoverUnavailable,
        session.syncStatusMessage,
        session.domain,
        session.title,
        strings.takeoverUnavailable,
        strings.liveBrowserTitle,
    ) {
        buildString {
            if (session.takeoverUnavailable) {
                append(strings.takeoverUnavailable)
            } else if (!session.syncStatusMessage.isNullOrBlank()) {
                append(session.syncStatusMessage)
            } else {
                append(session.domain.ifBlank { strings.liveBrowserTitle })
                val cleanTitle = session.title.trim()
                if (cleanTitle.isNotEmpty() && !cleanTitle.equals(session.domain, ignoreCase = true)) {
                    append(" · ")
                    append(cleanTitle)
                }
            }
        }
    }
    val targetBadgeText = when {
        session.isDaemonTarget && !session.daemonLabel.isNullOrBlank() ->
            strings.targetDaemonFmt(session.daemonLabel)
        session.isDaemonTarget ->
            strings.targetDaemon
        else ->
            strings.targetPhone
    }
    val targetBadgeBg = if (session.isDaemonTarget) colors.primary.copy(alpha = 0.16f) else colors.surfaceVariant
    val targetBadgeFg = if (session.isDaemonTarget) colors.primary else colors.onSurfaceVariant
    val controlLabel = when {
        session.userHasControl -> strings.returnControl
        session.takeoverConnecting -> strings.statusLoading
        else -> strings.takeControl
    }
    val controlBg = if (session.userHasControl || session.takeoverConnecting) colors.surfaceVariant else colors.primary
    val controlFg = if (session.userHasControl || session.takeoverConnecting) colors.onSurface else colors.onPrimary
    val controlClick = if (session.userHasControl) onReturnControl else onTakeControl
    val showSyncAction = session.canSyncToWorkspace && onSyncToWorkspace != null

    if (showSyncAction) {
        val syncLabel = if (session.syncingToWorkspace) strings.syncingToWorkspace else strings.syncToWorkspace
        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(LiveBarShape)
                .background(colors.surfaceElevated)
                .border(1.dp, colors.borderSubtle, LiveBarShape)
                .padding(horizontal = 10.dp, vertical = 7.dp)
                .testTag("chat.browser.bar"),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LiveBrowserStatusDot(statusText = statusText, color = dotColor)
                LiveBrowserTargetBadge(
                    text = targetBadgeText,
                    background = targetBadgeBg,
                    foreground = targetBadgeFg,
                )
                Text(
                    text = headline,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).testTag("chat.browser.title"),
                )
                LiveBrowserCloseButton(
                    contentDescription = strings.closeSession,
                    colors = colors,
                    onClick = onClose,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
            ) {
                LiveBrowserSyncPill(
                    label = syncLabel,
                    contentDescription = strings.syncToWorkspaceCd,
                    enabled = !session.syncingToWorkspace,
                    colors = colors,
                    onClick = onSyncToWorkspace,
                )
                LiveBrowserControlPill(
                    label = controlLabel,
                    enabled = !session.takeoverConnecting,
                    background = controlBg,
                    foreground = controlFg,
                    onClick = controlClick,
                )
            }
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .clip(LiveBarShape)
                .background(colors.surfaceElevated)
                .border(1.dp, colors.borderSubtle, LiveBarShape)
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag("chat.browser.bar"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LiveBrowserStatusDot(statusText = statusText, color = dotColor)
            LiveBrowserTargetBadge(
                text = targetBadgeText,
                background = targetBadgeBg,
                foreground = targetBadgeFg,
            )
            Text(
                text = headline,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).testTag("chat.browser.title"),
            )
            LiveBrowserControlPill(
                label = controlLabel,
                enabled = !session.takeoverConnecting,
                background = controlBg,
                foreground = controlFg,
                onClick = controlClick,
            )
            LiveBrowserCloseButton(
                contentDescription = strings.closeSession,
                colors = colors,
                onClick = onClose,
            )
        }
    }
}

@Composable
private fun LiveBrowserStatusDot(
    statusText: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(7.dp)
            .clip(CircleShape)
            .background(color)
            .semantics { contentDescription = statusText }
            .testTag("chat.browser.status"),
    )
}

@Composable
private fun LiveBrowserTargetBadge(
    text: String,
    background: Color,
    foreground: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .widthIn(max = 132.dp)
            .clip(LivePillShape)
            .background(background)
            .border(1.dp, foreground.copy(alpha = 0.28f), LivePillShape)
            .padding(horizontal = 7.dp, vertical = 2.dp)
            .testTag("chat.browser.target-badge"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = foreground,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LiveBrowserControlPill(
    label: String,
    enabled: Boolean,
    background: Color,
    foreground: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(LivePillShape)
            .background(background)
            .semantics { contentDescription = label }
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .heightIn(min = 34.dp)
            .padding(horizontal = 11.dp, vertical = 6.dp)
            .testTag("chat.browser.take-control"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = foreground,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun LiveBrowserSyncPill(
    label: String,
    contentDescription: String,
    enabled: Boolean,
    colors: BrowserUiColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(LivePillShape)
            .background(colors.surfaceVariant)
            .border(1.dp, colors.borderSubtle, LivePillShape)
            .semantics { this.contentDescription = contentDescription }
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .heightIn(min = 34.dp)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag("chat.browser.sync-workspace"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = colors.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LiveBrowserCloseButton(
    contentDescription: String,
    colors: BrowserUiColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(colors.surfaceVariant)
            .semantics { this.contentDescription = contentDescription }
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("chat.browser.close"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "✕",
            fontSize = 12.sp,
            color = colors.onSurfaceVariant,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}
