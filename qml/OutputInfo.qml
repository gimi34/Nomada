import QtQml

// Qué le pasa a la señal de la canción que suena hasta el dispositivo (player.outputInfo), al día con cada
// ajuste que lo cambia. La usan la «Información» del escritorio y la de Android (build.sh la copia).
QtObject {
    property bool active: true
    readonly property var rows: {
        if (!active)
            return []
        player.audioInfo; player.outputFormat; player.volume; player.muted; player.balance
        player.equalizer.enabled; player.equalizer.preamp; player.equalizer.gains
        player.parametric.enabled; player.parametric.preamp; player.parametric.bands
        player.crossfeed.enabled
        player.limiter.enabled; player.limiter.ceiling
        appSettings.replayGain; appSettings.crossfade; appSettings.speed
        return player.outputInfo().rows ?? []
    }
}
