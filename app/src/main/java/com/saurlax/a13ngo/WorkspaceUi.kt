package com.saurlax.a13ngo

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val workspaceColors = lightColorScheme(
    primary = Color(0xFF4F46D1),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEAE7FF),
    onPrimaryContainer = Color(0xFF302585),
    background = Color.White,
    onBackground = Color(0xFF1D1B27),
    surface = Color.White,
    onSurface = Color(0xFF1D1B27),
    surfaceVariant = Color(0xFFEFEDF6),
    onSurfaceVariant = Color(0xFF575266),
    outline = Color(0xFF81798F),
)

@Composable
internal fun GoTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = workspaceColors, content = content)

@Composable
internal fun WorkspaceChooser(
    localReady: Boolean,
    autoLaunch: Boolean,
    onAutoLaunchChange: (Boolean) -> Unit,
    onLocal: () -> Unit,
    onRemote: () -> Unit,
) {
    WorkspaceColumn {
        Spacer(Modifier.height(36.dp))
        Box(
            Modifier.size(72.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(24.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Image(painterResource(R.drawable.a13n_logo), contentDescription = null, Modifier.size(64.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.workspace_choose),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(32.dp))
        WorkspaceOption(
            R.string.local_title,
            R.string.local_description,
            WorkspaceIcon.Local,
            badge = if (localReady) stringResource(R.string.local_ready_badge) else null,
            onClick = onLocal,
        )
        Spacer(Modifier.height(12.dp))
        WorkspaceOption(
            R.string.remote_title, R.string.remote_description, WorkspaceIcon.Remote, onClick = onRemote,
        )
        if (localReady) {
            Spacer(Modifier.height(18.dp))
            Row(
                Modifier.fillMaxWidth()
                    .toggleable(value = autoLaunch, role = Role.Switch, onValueChange = onAutoLaunchChange)
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.local_auto_launch),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Switch(checked = autoLaunch, onCheckedChange = null)
            }
        }
    }
}

@Composable
private fun WorkspaceOption(
    @StringRes title: Int,
    @StringRes description: Int,
    icon: WorkspaceIcon,
    badge: String? = null,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                WorkspaceGlyph(icon, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    stringResource(description), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (badge != null) {
                    Spacer(Modifier.height(2.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            badge,
                            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
            WorkspaceGlyph(WorkspaceIcon.Next)
        }
    }
}

@Composable
internal fun GoHeader(@StringRes title: Int, onBack: () -> Unit) {
    val description = stringResource(R.string.mobile_back)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.semantics { contentDescription = description }) {
            WorkspaceGlyph(WorkspaceIcon.Back)
        }
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun RemoteConnection(
    link: String,
    accessKey: String,
    invalid: Boolean,
    recentLinks: List<String>,
    onLinkChange: (String) -> Unit,
    onKeyChange: (String) -> Unit,
    onConnect: () -> Unit,
) {
    val focus = LocalFocusManager.current
    val connect = {
        focus.clearFocus()
        onConnect()
    }
    WorkspaceColumn {
        Spacer(Modifier.height(24.dp))
        Text(stringResource(R.string.remote_heading), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.remote_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            value = link,
            onValueChange = onLinkChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.remote_address)) },
            placeholder = { Text("https://workbench.example.com") },
            supportingText = if (invalid) ({ Text(stringResource(R.string.remote_invalid)) }) else null,
            isError = invalid,
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Next,
            ),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = accessKey,
            onValueChange = onKeyChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.remote_key)) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { if (link.isNotBlank()) connect() }),
        )
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = connect,
            enabled = link.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.remote_connect)) }
        if (recentLinks.isNotEmpty()) {
            Spacer(Modifier.height(24.dp))
            Text(
                stringResource(R.string.remote_recent),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                recentLinks.forEach { saved ->
                    OutlinedButton(
                        onClick = { onLinkChange(saved) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(saved, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
internal fun WorkspaceStatus(
    @StringRes title: Int,
    progress: Float? = null,
    busy: Boolean = false,
    details: String? = null,
    retry: (() -> Unit)? = null,
) {
    val loading = progress != null || busy
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (loading) {
                AnimatedGoLogo(Modifier.size(88.dp))
                Spacer(Modifier.height(22.dp))
                val bar = Modifier.width(168.dp).height(6.dp)
                if (progress == null) LinearProgressIndicator(modifier = bar)
                else LinearProgressIndicator(progress = { progress }, modifier = bar, gapSize = 0.dp,
                    drawStopIndicator = {})
                Spacer(Modifier.height(14.dp))
            }
            Text(
                stringResource(title),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = if (loading) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (!details.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (retry != null) {
                Spacer(Modifier.height(16.dp))
                Button(onClick = retry) { Text(stringResource(R.string.retry)) }
            }
        }
    }
}

@Composable
private fun WorkspaceColumn(content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            content = content,
        )
    }
}

private enum class WorkspaceIcon { Local, Remote, Back, Next }

@Composable
private fun WorkspaceGlyph(icon: WorkspaceIcon, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Canvas(Modifier.size(22.dp)) {
        val unit = size.width / 22
        val stroke = 1.55.dp.toPx()
        fun point(x: Float, y: Float) = Offset(x * unit, y * unit)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, point(x1, y1), point(x2, y2), stroke, cap = StrokeCap.Round)
        fun outline(x: Float, y: Float, w: Float, h: Float, radius: Float) =
            drawRoundRect(
                color, point(x, y), Size(w * unit, h * unit),
                CornerRadius(radius * unit), style = Stroke(stroke),
            )
        when (icon) {
            WorkspaceIcon.Local -> {
                outline(5.5f, 2.5f, 11f, 17f, 2.5f)
                line(10f, 16.5f, 12f, 16.5f)
            }
            WorkspaceIcon.Remote -> {
                outline(2.5f, 4.5f, 17f, 11.5f, 2f)
                line(11f, 16f, 11f, 19.5f)
                line(7.5f, 19.5f, 14.5f, 19.5f)
            }
            WorkspaceIcon.Back -> {
                line(5f, 11f, 17f, 11f)
                line(5f, 11f, 10f, 6f)
                line(5f, 11f, 10f, 16f)
            }
            WorkspaceIcon.Next -> {
                line(9f, 6f, 14f, 11f)
                line(14f, 11f, 9f, 16f)
            }
        }
    }
}
