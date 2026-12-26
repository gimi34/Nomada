package io.github.gimi34.nomada.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gimi34.nomada.library.ImportedProfile
import io.github.gimi34.nomada.library.Profile
import io.github.gimi34.nomada.library.ProfileManager
import io.github.gimi34.nomada.library.ProfileSettings
import io.github.gimi34.nomada.library.ProfileType
import io.github.gimi34.nomada.library.Profiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lo que pide el diálogo del nombre: crear desde cero, duplicar, importar o renombrar. */
private data class NameRequest(
    val title: String,
    val initial: String,
    val action: String,
    val type: ProfileType? = null,   // null: se elige en el diálogo (perfil nuevo)
    val except: String = "",         // al renombrar, el propio perfil no cuenta como nombre ocupado
    val onDone: (String, ProfileType) -> Unit,
)

fun profileSummary(active: Profile, count: Int) = "«${active.name}» en uso · ${if (count == 1) "1 perfil" else "$count perfiles"}"

/** Configuración › Perfiles: como en escritorio. */
@Composable
fun ProfilesSettings() {
    val app = LocalApp.current
    val context = LocalContext.current.applicationContext
    val items by Profiles.items.collectAsState()
    val active by Profiles.active.collectAsState()
    val default by Profiles.defaultProfile.collectAsState()
    val scope = rememberCoroutineScope()
    var nameRequest by remember { mutableStateOf<NameRequest?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, Profile>?>(null) }  // ("restore" | "remove", perfil)
    var exporting by remember { mutableStateOf<Profile?>(null) }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        val profile = exporting ?: return@rememberLauncherForActivityResult
        exporting = null
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(ProfileManager.export(context, profile.id).toByteArray()) }
                }.isSuccess
            }
            app.toast(if (ok) "Perfil «${profile.name}» exportado" else "No se pudo guardar el archivo")
        }
    }

    fun create(name: String, type: ProfileType, settings: ProfileSettings?, verb: String) {
        val id = ProfileManager.create(context, name, type, settings)
        app.toast("Perfil «${Profiles.of(id).name}» $verb")
    }

    fun startImport(imported: ImportedProfile) {
        nameRequest = NameRequest("Importar perfil", Profiles.freeName(imported.name, "importado"), "Importar", imported.type) { name, type ->
            create(name, type, imported.settings, "importado")
        }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() } }.getOrNull()
            }
            ProfileManager.read(text).onSuccess(::startImport).onFailure { app.toast(it.message ?: "No se pudo leer el archivo") }
        }
    }

    SubPage("Perfiles") {
        LazyColumn(contentPadding = PaddingValues(bottom = app.dockHeight + 16.dp)) {
            item {
                Text(
                    "Cada perfil tiene su biblioteca, su cola, sus playlists, su historial y sus ajustes. Las favoritas y los presets " +
                        "del paramétrico son comunes. Cámbialo desde el menú lateral.",
                    color = TextMain.copy(alpha = DIM), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            items(items, key = { it.id }) { profile ->
                ProfileRow(
                    profile, current = profile.id == active.id, opensFirst = profile.id == default,
                    onUse = { app.switchProfile(profile.id, keepPages = true) },
                    onRename = {
                        nameRequest = NameRequest("Cambiar nombre", profile.name, "Guardar", profile.type, except = profile.id) { name, _ ->
                            Profiles.rename(context, profile.id, name)
                        }
                    },
                    onDuplicate = {
                        nameRequest = NameRequest("Duplicar «${profile.name}»", Profiles.freeName(profile.name, "copia"), "Duplicar", profile.type) { name, type ->
                            create(name, type, ProfileManager.settingsOf(context, profile.id), "creado")
                        }
                    },
                    onExport = {
                        exporting = profile
                        exporter.launch(profile.name.replace(Regex("[\\\\/:*?\"<>|]"), "").trim().ifEmpty { "perfil" } + ".json")
                    },
                    onRestore = { confirm = "restore" to profile },
                    onRemove = { confirm = "remove" to profile },
                )
            }
            item {
                TwoButtons(
                    Icons.Rounded.Add, "Nuevo perfil", {
                        nameRequest = NameRequest("Nuevo perfil", "", "Crear") { name, type -> create(name, type, null, "creado") }
                    },
                    Icons.Rounded.FileDownload, "Importar", { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                    Modifier.padding(top = 8.dp),
                )
            }
            item { GroupHeader("Al abrir Nómada") }
            val choices = listOf("" to "El último que usaste") + items.map { it.id to it.name }
            items(choices, key = { "d" + it.first }) { (id, name) ->
                Row(
                    Modifier.fillMaxWidth().pressable(0.98f) { Profiles.setDefault(context, id) }.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = default == id, onClick = { Profiles.setDefault(context, id) }, colors = RadioButtonDefaults.colors(selectedColor = Accent))
                    Text(name, fontSize = 16.sp)
                }
            }
        }
    }

    nameRequest?.let { request -> NameDialog(request) { nameRequest = null } }

    confirm?.let { (what, profile) ->
        val remove = what == "remove"
        AlertDialog(
            onDismissRequest = { confirm = null },
            containerColor = SurfaceHigh,
            shape = RoundedCornerShape(24.dp),
            title = { Text(if (remove) "¿Eliminar «${profile.name}»?" else "¿Restaurar «${profile.name}»?") },
            text = {
                Text(
                    if (remove) "Se borran su lista, su cola, sus playlists, su historial y sus ajustes. Las canciones no se tocan." +
                        (if (profile.id == active.id) " Antes se pasa a «${Profiles.of(Profiles.NORMAL).name}»." else "")
                    else "Sus ajustes (tema, letras, sonido${if (profile.podcast) ", velocidad, temporadas" else ""}) vuelven a los de fábrica. " +
                        "Se quedan su biblioteca, sus playlists y su historial.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    scope.launch {
                        if (remove) {
                            if (profile.id == active.id) app.switchProfile(Profiles.NORMAL, keepPages = true) {
                                ProfileManager.remove(context, profile.id)
                            } else {
                                ProfileManager.remove(context, profile.id)
                                app.toast("Perfil «${profile.name}» eliminado")
                            }
                        } else {
                            ProfileManager.restore(context, profile.id)
                            app.toast("Valores de «${Profiles.of(profile.id).name}» restaurados")
                        }
                    }
                }) { Text(if (remove) "Eliminar" else "Restaurar", color = Accent) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancelar", color = TextMain) } },
        )
    }
}

@Composable
private fun ProfileRow(
    profile: Profile, current: Boolean, opensFirst: Boolean,
    onUse: () -> Unit, onRename: () -> Unit, onDuplicate: () -> Unit, onExport: () -> Unit, onRestore: () -> Unit, onRemove: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val bg by animateColorAsState(if (current) Accent.copy(alpha = 0.14f) else Color.Transparent, motion(MOTION_FAST), label = "profileRow")
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .background(bg, RoundedCornerShape(18.dp))
            .pressable(0.98f, onClick = { if (!current) onUse() })
            .padding(start = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TintedIcon(if (profile.podcast) Icons.Rounded.Podcasts else Icons.Rounded.MusicNote, 42.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(profile.name, fontSize = 16.sp, fontWeight = if (current) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(profile.typeName, "De fábrica".takeIf { profile.builtin }, "Al abrir".takeIf { opensFirst }).joinToString(" · "),
                fontSize = 12.sp, color = TextMain.copy(alpha = DIM),
            )
        }
        if (current) Text("En uso", color = Accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        else TextButton(onClick = onUse) { Text("Usar", color = Accent) }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Más opciones de «${profile.name}»") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = SurfaceHigh, shape = RoundedCornerShape(16.dp)) {
                @Composable
                fun entry(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, action: () -> Unit) = DropdownMenuItem(
                    text = { Text(text) }, leadingIcon = { Icon(icon, null) }, onClick = { menu = false; action() },
                )
                entry(Icons.Rounded.Edit, "Cambiar nombre", onRename)
                entry(Icons.Rounded.ContentCopy, "Duplicar", onDuplicate)
                entry(Icons.Rounded.FileUpload, "Exportar", onExport)
                entry(Icons.Rounded.RestartAlt, "Restaurar valores", onRestore)
                if (!profile.builtin) entry(Icons.Rounded.Delete, "Eliminar", onRemove)
            }
        }
    }
}

@Composable
private fun NameDialog(request: NameRequest, onClose: () -> Unit) {
    var name by remember { mutableStateOf(TextFieldValue(request.initial, TextRange(0, request.initial.length))) }
    var type by remember { mutableStateOf(request.type ?: ProfileType.Music) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val clean = Profiles.cleanName(name.text)
    val taken = clean.isNotEmpty() && Profiles.nameTaken(clean, request.except)
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = SurfaceHigh,
        shape = RoundedCornerShape(24.dp),
        title = { Text(request.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { if (it.text.length <= Profiles.NAME_MAX) name = it }, singleLine = true,
                    placeholder = { Text("Nombre") }, isError = taken,
                    supportingText = if (taken) ({ Text("Ya hay un perfil con ese nombre") }) else null,
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Accent, cursorColor = Accent),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                if (request.type == null) {
                    Text("Tipo", fontSize = 14.sp, color = TextMain.copy(alpha = DIM))
                    Pills(listOf("Música", "Podcast"), if (type == ProfileType.Podcast) "Podcast" else "Música", inset = 0.dp) {
                        type = if (it == "Podcast") ProfileType.Podcast else ProfileType.Music
                    }
                    Text(
                        if (type == ProfileType.Podcast) "Episodios con su progreso, temporadas, velocidad y saltos de 15 y 30 s."
                        else "Canciones, álbumes, artistas y letras.",
                        fontSize = 12.sp, color = TextMain.copy(alpha = DIM),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { request.onDone(clean, type); onClose() }, enabled = clean.isNotEmpty() && !taken) {
                Text(request.action, color = if (clean.isNotEmpty() && !taken) Accent else TextMain.copy(alpha = 0.4f))
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancelar", color = TextMain) } },
    )
}
