package org.minerva.juno.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.minerva.juno.ui.theme.Accent
import org.minerva.juno.ui.theme.Archivo
import org.minerva.juno.ui.theme.Body
import org.minerva.juno.ui.theme.Hair
import org.minerva.juno.ui.theme.HairStrong
import org.minerva.juno.ui.theme.Ink
import org.minerva.juno.ui.theme.Label
import org.minerva.juno.ui.theme.Muted
import org.minerva.juno.ui.theme.OnAccent
import org.minerva.juno.ui.theme.Panel
import org.minerva.juno.ui.theme.PanelHi

/** Soft warm divider line. */
@Composable
fun HairLine(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Hair))
}

/** Cozy rounded card container for grouped settings, info, and transfers. */
@Composable
fun SoftCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Panel)
            .border(1.dp, Hair, RoundedCornerShape(16.dp))
            .padding(16.dp),
        content = content,
    )
}

/** Friendly pill chip — optionally tappable. */
@Composable
fun TagChip(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    tint: Color = Accent,
    onClick: (() -> Unit)? = null,
) {
    val bg = if (selected) tint.copy(alpha = 0.18f) else PanelHi
    val borderColor = if (selected) tint.copy(alpha = 0.45f) else Hair
    val textColor = if (selected) tint else Ink.copy(alpha = 0.88f)
    Box(
        modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(999.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 13.dp, vertical = 7.dp),
    ) {
        Text(
            text = text,
            style = Label,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Warm, inviting primary pill button. */
@Composable
fun PrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Accent)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = OnAccent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            fontFamily = Archivo,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            color = OnAccent,
            maxLines = 1,
        )
    }
}

/** Friendly secondary button with soft warm fill and border. */
@Composable
fun GhostButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(PanelHi)
            .border(1.dp, HairStrong, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = Ink, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            fontFamily = Archivo,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.5.sp,
            color = Ink,
            maxLines = 1,
        )
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(PanelHi)
                .border(1.dp, Hair, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = Accent, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = title,
            fontFamily = Archivo,
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp,
            color = Ink,
            textAlign = TextAlign.Center,
        )
        Text(
            text = body,
            style = Body,
            color = Muted,
            textAlign = TextAlign.Center,
        )
    }
}
