package io.github.gimi34.nomada.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gimi34.nomada.library.Navidrome
import kotlinx.coroutines.launch

/** Resumen para el índice de Ajustes. */
fun serverSummary(state: Navidrome.State): String = when {
    state.busy -> "Sincronizando…"
    state.server == null -> "Sin servidor"
    else -> "${state.server.url.substringAfter("://")} · ${if (state.count == 1) "1 canción" else "${state.count} canciones"}"
}

/** Servidor Navidrome del perfil: conectar, sincronizar, desconectar (como la tarjeta de la versión de escritorio). */
@Composable
fun ServerSettings() {
    val app = LocalApp.current
    val context = LocalContext.current.applicationContext
    val state by Navidrome.state.collectAsState()
    val scope = rememberCoroutineScope()
    var url by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var forgetting by remember { mutableStateOf(false) }
    val server = state.server
    val dim = TextMain.copy(alpha = DIM)
    val fieldColors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Accent, cursorColor = Accent, focusedLabelColor = Accent)

    fun connect() {
        val p = password
        password = ""
        scope.launch { Navidrome.connect(context, url, user, p) }
    }

    SubPage("Servidor") {
        LazyColumn(contentPadding = PaddingValues(bottom = app.dockHeight + 16.dp)) {
            item {
                GroupHeader("Navidrome")
                Text(
                    "Las canciones de tu servidor entran en la biblioteca de «${app.profile.name}» y suenan por streaming, sin descargarlas. " +
                        "La contraseña no se guarda en el teléfono.",
                    color = dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            if (server == null) {
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        OutlinedTextField(
                            value = url, onValueChange = { url = it }, singleLine = true,
                            label = { Text("Servidor") }, placeholder = { Text("http://192.168.1.10:4533") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                            colors = fieldColors, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = user, onValueChange = { user = it }, singleLine = true, label = { Text("Usuario") },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            colors = fieldColors, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = password, onValueChange = { password = it }, singleLine = true, label = { Text("Contraseña") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                            colors = fieldColors, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = ::connect,
                            enabled = !state.busy && url.isNotBlank() && user.isNotBlank() && password.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black),
                        ) {
                            if (state.busy) CircularProgressIndicator(Modifier.size(20.dp), color = Color.Black, strokeWidth = 2.dp)
                            else Text("Conectar", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            } else {
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        TintedIcon(Icons.Rounded.Cloud, 44.dp)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${server.user} en ${server.url.substringAfter("://")}", fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (state.busy) "Sincronizando…" else if (state.count == 1) "1 canción" else "${state.count} canciones",
                                color = dim, fontSize = 13.sp,
                            )
                        }
                        if (state.busy) CircularProgressIndicator(Modifier.size(22.dp), color = Accent, strokeWidth = 2.dp)
                    }
                }
                item {
                    TwoButtons(
                        Icons.Rounded.Sync, "Sincronizar", { if (!state.busy) scope.launch { Navidrome.sync(context) } },
                        Icons.Rounded.CloudOff, "Desconectar", { forgetting = true },
                    )
                }
                item {
                    Text(
                        "Van en la carpeta «${Navidrome.FOLDER}» de Ajustes › Biblioteca, por si quieres ocultarlas un rato.",
                        color = dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                }
            }
            if (state.error.isNotEmpty()) item {
                Text(state.error, color = Color(0xFFFF6B6B), fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }
        }
    }
    if (forgetting) AlertDialog(
        onDismissRequest = { forgetting = false },
        containerColor = SurfaceHigh,
        shape = RoundedCornerShape(24.dp),
        title = { Text("¿Desconectar de Navidrome?") },
        text = { Text("Las canciones del servidor saldrán de la biblioteca de «${app.profile.name}». En el servidor no se borra nada; si vuelves a conectarte, regresan.") },
        confirmButton = {
            TextButton(onClick = {
                forgetting = false
                scope.launch { Navidrome.forget(context); app.toast("Desconectado de Navidrome") }
            }) { Text("Desconectar", color = Accent) }
        },
        dismissButton = { TextButton(onClick = { forgetting = false }) { Text("Cancelar", color = TextMain) } },
    )
}
