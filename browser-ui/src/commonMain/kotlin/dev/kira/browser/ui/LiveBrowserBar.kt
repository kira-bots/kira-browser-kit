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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
    colors: BrowserUiColors = BrowserUiColors(),
    strings: BrowserUiStrings = BrowserUiStrings(),
) {
    val shape = RoundedCornerShape(14.dp)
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
    val headline = buildString {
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
    val targetBadgeText = when {
        session.isDaemonTarget && !session.daemonLabel.isNullOrBlank() ->
            strings.targetDaemonFmt(session.daemonLabel)
        session.isDaemonTarget ->
            strings.targetDaemon
        else ->
            strings.targetPhone
    }
    val targetBadgeShape = RoundedCornerShape(999.dp)
    val targetBadgeBg = if (session.isDaemonTarget) colors.primary.copy(alpha = 0.16f) else colors.surfaceVariant
    val targetBadgeFg = if (session.isDaemonTarget) colors.primary else colors.onSurfaceVariant
    val controlLabel = when {
        session.userHasControl -> strings.returnControl
        session.takeoverConnecting -> strings.statusLoading
        else -> strings.takeControl
    }
    val controlShape = RoundedCornerShape(999.dp)
    val controlBg = if (session.userHasControl || session.takeoverConnecting) colors.surfaceVariant else colors.primary
    val controlFg = if (session.userHasControl || session.takeoverConnecting) colors.onSurface else colors.onPrimary
    val showSyncAction = session.canSyncToWorkspace && onSyncToWorkspace != null

    val targetBadge: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .widthIn(max = 132.dp)
                .clip(targetBadgeShape)
                .background(targetBadgeBg)
                .border(1.dp, targetBadgeFg.copy(alpha = 0.28f), targetBadgeShape)
                .padding(horizontal = 7.dp, vertical = 2.dp)
                .testTag("chat.browser.target-badge"),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = targetBadgeText,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = targetBadgeFg,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    val controlButton: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .clip(controlShape)
                .background(controlBg)
                .semantics { contentDescription = controlLabel }
                .clickable(
                    enabled = !session.takeoverConnecting,
                    role = Role.Button,
                    onClick = if (session.userHasControl) onReturnControl else onTakeControl,
                )
                .heightIn(min = 30.dp)
                .padding(horizontal = 11.dp, vertical = 5.dp)
                .testTag("chat.browser.take-control"),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = controlLabel,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = controlFg,
                maxLines = 1,
                softWrap = false,
            )
        }
    }

    val closeButton: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(colors.surfaceVariant)
                .semantics { contentDescription = strings.closeSession }
                .clickable(role = Role.Button, onClick = onClose)
                .testTag("chat.browser.close"),
            contentAlignment = Alignment.Center,
        ) {
            Text("✕", fontSize = 12.sp, color = colors.onSurfaceVariant)
        }
    }

    if (showSyncAction) {
        val syncLabel = if (session.syncingToWorkspace) strings.syncingToWorkspace else strings.syncToWorkspace
        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.surfaceElevated)
                .border(1.dp, colors.borderSubtle, shape)
                .padding(horizontal = 10.dp, vertical = 7.dp)
                .testTag("chat.browser.bar"),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                        .semantics { contentDescription = statusText }
                        .testTag("chat.browser.status"),
                )
                targetBadge()
                Text(
                    text = headline,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).testTag("chat.browser.title"),
                )
                closeButton()
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
            ) {
                Box(
                    modifier = Modifier
                        .clip(controlShape)
                        .background(colors.surfaceVariant)
                        .border(1.dp, colors.borderSubtle, controlShape)
                        .semantics { contentDescription = strings.syncToWorkspaceCd }
                        .clickable(
                            enabled = !session.syncingToWorkspace,
                            role = Role.Button,
                            onClick = onSyncToWorkspace,
                        )
                        .heightIn(min = 30.dp)
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                        .testTag("chat.browser.sync-workspace"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = syncLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                controlButton()
            }
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.surfaceElevated)
                .border(1.dp, colors.borderSubtle, shape)
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag("chat.browser.bar"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
                    .semantics { contentDescription = statusText }
                    .testTag("chat.browser.status"),
            )
            targetBadge()
            Text(
                text = headline,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).testTag("chat.browser.title"),
            )
            controlButton()
            closeButton()
        }
    }
}
