package com.wfsproject.wetubemusic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wfsproject.wetubemusic.App
import com.wfsproject.wetubemusic.R
import com.wfsproject.wetubemusic.core.JamCode
import com.wfsproject.wetubemusic.share

@Composable
fun RoomScreen() {
    val app = App.app
    val context = LocalContext.current
    val room by app.room.state.collectAsState()
    val settings by app.settings.state.collectAsState()
    var code by rememberSaveable { mutableStateOf("") }
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp, bottom = LocalBottomSpace.current)) {
            Text(stringResource(R.string.listen_together), style = MaterialTheme.typography.headlineMedium)
            val r = room
            if (r == null) {
                Text(stringResource(R.string.listen_together_text), Modifier.padding(top = 6.dp, bottom = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(settings.jamName, { v -> app.settings.update { it.copy(jamName = v.take(24)) } }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.your_name)) }, singleLine = true)
                Spacer(Modifier.height(16.dp))
                Button(onClick = app.room::create, Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(Icons.Rounded.Groups, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.start_room))
                }
                Text(stringResource(R.string.or_join), Modifier.padding(top = 26.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium)
                val valid = JamCode.normalize(code)
                val join = { valid?.let(app.room::join); Unit }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        code, { code = it.take(12) }, Modifier.weight(1f), label = { Text(stringResource(R.string.room_code)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { join() }),
                    )
                    Spacer(Modifier.width(12.dp))
                    FilledTonalButton(onClick = join, Modifier.height(52.dp), enabled = valid != null) { Text(stringResource(R.string.join)) }
                }
                Text(stringResource(R.string.room_note), Modifier.padding(top = 24.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            Spacer(Modifier.height(16.dp))
            Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.room_code), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(r.code, fontSize = 38.sp, fontWeight = FontWeight.Bold, letterSpacing = 5.sp)
                if (!r.joined) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.connecting), Modifier.padding(start = 10.dp))
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { context.share(app.getString(R.string.room_invite, JamCode.link(r.code), r.code)) }) {
                        Icon(Icons.Rounded.Share, null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.invite))
                    }
                    FilledTonalButton(onClick = app.room::leave) {
                        Icon(Icons.AutoMirrored.Rounded.Logout, null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(if (r.hosting) R.string.end_room else R.string.leave_room))
                    }
                }
            }
            if (r.hosting) {
                Spacer(Modifier.height(12.dp))
                SwitchRow(stringResource(R.string.guests_add), null, r.guestsAdd) { app.room.allow(r.guestsControl, it) }
                SwitchRow(stringResource(R.string.guests_control), stringResource(R.string.guests_control_text), r.guestsControl) { app.room.allow(it, r.guestsAdd) }
            } else if (r.joined) Text(stringResource(if (r.guestsControl) R.string.you_can_control else R.string.host_controls), Modifier.padding(top = 14.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (r.members.isNotEmpty()) Text(stringResource(R.string.listening_now), Modifier.padding(top = 22.dp, bottom = 6.dp), style = MaterialTheme.typography.titleLarge)
            r.members.forEach { m ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(38.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) { Text(m.name.take(1).uppercase(), color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold) }
                    Column(Modifier.padding(start = 14.dp)) {
                        Text(m.name, style = MaterialTheme.typography.bodyLarge)
                        val tag = listOfNotNull(stringResource(R.string.host).takeIf { m.id == r.host }, stringResource(R.string.you).takeIf { m.id == r.you }).joinToString(" · ")
                        if (tag.isNotEmpty()) Text(tag, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
