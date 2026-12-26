package io.github.gimi34.nomada.playback

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/** Por dónde sale la música: lo decide Android; aquí solo se muestra. */
data class Output(val kind: Kind, val name: String) {
    enum class Kind { Speaker, Wired, Bluetooth, Usb, Other }

    val label: String
        get() = when (kind) {
            Kind.Speaker -> "Altavoz del teléfono"
            Kind.Wired -> "Audífonos con cable"
            Kind.Bluetooth -> name.ifBlank { "Bluetooth" }
            Kind.Usb -> name.ifBlank { "USB" }
            Kind.Other -> name.ifBlank { "Otra salida" }
        }
}

private val BLUETOOTH = setOf(
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    26 /* BLE_HEADSET */, 27 /* BLE_SPEAKER */, 30 /* BLE_BROADCAST */, 23 /* HEARING_AID */,
)
private val WIRED = setOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET)
private val USB = setOf(AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY)

private fun describe(d: AudioDeviceInfo): Output {
    val kind = when (d.type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> Output.Kind.Speaker
        in WIRED -> Output.Kind.Wired
        in BLUETOOTH -> Output.Kind.Bluetooth
        in USB -> Output.Kind.Usb
        else -> Output.Kind.Other
    }
    return Output(kind, d.productName?.toString().orEmpty().takeIf { it != Build.MODEL }.orEmpty())
}

fun currentOutput(context: Context): Output {
    val am = context.getSystemService(AudioManager::class.java)
    if (Build.VERSION.SDK_INT >= 33) {
        val attrs = android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        runCatching { am.getAudioDevicesForAttributes(attrs) }.getOrNull()?.firstOrNull()?.let { return describe(it) }
    }
    // Sin esa consulta: lo que Android suele preferir (Bluetooth, luego cable, luego altavoz)
    val outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
    return (outs.firstOrNull { it.type in BLUETOOTH && it.type != AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
        ?: outs.firstOrNull { it.type in WIRED || it.type in USB })
        ?.let(::describe) ?: Output(Output.Kind.Speaker, "")
}

/** La salida actual; cambia sola al conectar o desconectar algo. */
@Composable
fun rememberOutput(): Output {
    val context = LocalContext.current
    var output by remember { mutableStateOf(currentOutput(context)) }
    DisposableEffect(context) {
        val am = context.getSystemService(AudioManager::class.java)
        val handler = Handler(Looper.getMainLooper())
        val refresh = Runnable { output = currentOutput(context) }
        val callback = object : AudioDeviceCallback() {
            // Android tarda un momento en mover la ruta tras avisar
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) {
                refresh.run(); handler.postDelayed(refresh, 800)
            }
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) {
                refresh.run(); handler.postDelayed(refresh, 800)
            }
        }
        am.registerAudioDeviceCallback(callback, handler)
        onDispose {
            am.unregisterAudioDeviceCallback(callback)
            handler.removeCallbacksAndMessages(null)
        }
    }
    return output
}
