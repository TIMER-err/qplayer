package dev.t1m3.qplayer.app.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.t1m3.qplayer.app.bridge.SourceAccountRow
import dev.t1m3.qplayer.app.components.SourceAccountAction
import dev.t1m3.qplayer.app.components.coverModel
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.PageHost

/**
 * `SourceAccountDialog.qml`: one source's account sheet, opened from its AccountPage row.
 * No headline; an 80 dp account header card, then 52 dp action lines: sign in / sign in
 * again, and sign out (danger) once signed in. An action closes the sheet, then asks the
 * page to log in ([onRequestLogin]) or out ([onRequestLogout]).
 *
 * The last non-null [row] stays on screen through the exit motion.
 */
@Composable
fun SourceAccountDialog(
    host: PageHost,
    row: SourceAccountRow?,
    show: Boolean,
    onDismiss: () -> Unit,
    onRequestLogin: () -> Unit,
    onRequestLogout: () -> Unit,
) {
    val bridge = host.bridge
    val colors = Ui.colors
    val lastRow = remember { arrayOfNulls<SourceAccountRow>(1) }
    if (row != null) lastRow[0] = row
    val shownRow = lastRow[0]
    val signedIn = shownRow?.loggedIn == true

    MiuixDialog(
        show = show,
        onDismissRequest = onDismiss,
        showAcceptButton = false,
        rejectText = bridge.text("common.cancel"),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(80.dp)
                    .background(colors.surfaceRaised, RoundedCornerShape(Ui.radiusLg)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.width(Ui.space4))
                Box(
                    Modifier
                        .size(48.dp)
                        .background(if (signedIn) colors.accentSoft else colors.surfaceSunken, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph("person", size = 26.dp, color = if (signedIn) colors.accent else colors.textTertiary)
                    val avatar = shownRow?.avatarUrl.orEmpty()
                    if (avatar.isNotEmpty()) {
                        AsyncImage(
                            model = remember(avatar) { coverModel(avatar) },
                            contentDescription = null,
                            modifier = Modifier.size(48.dp).clip(CircleShape),
                            contentScale = ContentScale.Crop,
                        )
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    BasicText(
                        when {
                            !signedIn -> bridge.text("account.source.signedOut")
                            shownRow?.displayName.isNullOrEmpty() -> bridge.text("account.anonymous")
                            else -> shownRow!!.displayName
                        },
                        style = uiText(
                            Ui.textHeadline,
                            bold = true,
                            color = if (signedIn) colors.textPrimary else colors.textSecondary,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    BasicText(
                        when {
                            shownRow == null -> ""
                            shownRow.primary -> shownRow.sourceName + " · " + bridge.text("account.source.primary")
                            else -> shownRow.sourceName
                        },
                        style = uiText(Ui.textCallout, color = colors.textSecondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(Ui.space4))
            }
            Spacer(Modifier.height(Ui.space2))
            SourceAccountAction(
                icon = "login",
                text = bridge.text(if (signedIn) "account.source.relogin" else "account.source.login"),
                onClick = {
                    onDismiss()
                    onRequestLogin()
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            )
            if (signedIn) {
                SourceAccountAction(
                    icon = "logout",
                    text = bridge.text("account.logout"),
                    onClick = {
                        onDismiss()
                        onRequestLogout()
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    danger = true,
                )
            }
        }
    }
}
