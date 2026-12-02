# Nómada — guía para Claude

Reproductor de música de escritorio: Python 3.14 + PySide6 6.12 (QML, estilo FluentWinUI3) + mutagen + numpy.
Responde siempre en español. Entorno: `.venv` creado con `uv` (no tiene `pip`; instala con
`uv pip install --python .venv/Scripts/python.exe <paquete>`).

## Antes de implementar algo: consulta el grafo

El grafo de graphify (`graphify-out/graph.json`, ignorado por git) es el mapa del código Python.
Úsalo para saber dónde va un cambio y qué toca, antes de leer archivos:

```bash
.venv/Scripts/python.exe -m graphify query "¿qué usa X / dónde se guarda Y?"   # contexto amplio
.venv/Scripts/python.exe -m graphify path "player_player" "levels_levelmeter"   # cómo se conectan dos cosas
.venv/Scripts/python.exe -m graphify explain "PlaylistModel"                    # qué es un nodo
.venv/Scripts/python.exe -m graphify update .                                   # tras cambiar código (sin LLM)
```

- Si un nombre es ambiguo (p. ej. `Player` es la clase y también `player.py`), usa el ID del nodo
  (`archivo_clase` en minúsculas: `player_player`); `explain` lo muestra.
- Ejecuta `graphify update .` al terminar cada cambio de código, para que el grafo no quede viejo.
- Límites del grafo: **no contiene los `.qml`** (búscalos con Grep en `qml/`), y los nodos `readme_*`
  del README no están unidos a los del código.
- No llames a `.venv/Scripts/graphify.exe`: Smart App Control lo bloquea. Usa `python -m graphify`.

## Arquitectura (según el grafo)

- **`Player`** (`player.py`) es el director: es dueño de `PlaylistModel`, `AlbumModel`,
  `LevelMeter`, `Equalizer`, `AudioEngine`, `Crossfade`, `SleepTimer`, `Favorites`, `Playlists`, `UpNext` (cola),
  `Library` (carpetas vigiladas), `CoverAccent` (tema dinámico) y `ListeningStats`, y usa `CoverProvider`.
  Es el nodo más conectado y el puente entre comunidades.
  QML solo habla con las propiedades de contexto de `main.py`: `player`, `appSettings`,
  `songSearch`, `albumSearch`, `iconFont`.
- **Contexto de reproducción:** `Player.albumKey` es "" (toda la lista), una clave de álbum, `"favorites"`
  o `"playlist:<id>"`; `_context_indices` elige el modelo (`AlbumModel` o `Playlists`).
  La cola (`UpNext`) va antes que el contexto; `_resume` recuerda dónde seguir la lista después. `_next_index` no tiene efectos
  (el crossfade la consulta por adelantado); `_advance` es quien saca de la cola.
- **Biblioteca:** `library.py` guarda las carpetas (`QSettings` "folders"), las escanea en `QThreadPool`
  al abrir y las vigila (`QFileSystemWatcher`); avisa a `Player` de canciones nuevas y borradas.
  La primera vez adopta las carpetas de la lista que ya había. Quitar varias filas: `PlaylistModel.remove_rows`
  (una sola reconstrucción de álbumes).
- **Playlists y Favoritas:** `playlists.py` (`Playlists`) guarda las playlists por ruta en
  `playlists.json` (carpeta de datos de la app, escritura atómica) y copia la imagen elegida a
  `portadas-playlists/` recortada a 600 px (nombre nuevo en cada cambio: QML cachea por URL).
  Favoritas (`favorites.py`, en `QSettings`, la más reciente primero) aparece como la primera playlist.
- **Estadísticas:** `stats.py`, SQLite en `QStandardPaths.AppDataLocation` (`estadisticas.sqlite`).
  `Player` llama a `set_track` en `_load`/`_unload` (no en `trackChanged`, que también salta al quitar filas).
- **Una función nueva con estado propio va en su propia clase y archivo**, como `levels.py`
  (`LevelMeter`): `Player` la crea y la expone con una `Property(QObject, ..., constant=True)`.
  No sigas engordando `Player` (ya tiene 56 métodos).
- **Camino del audio:** `QMediaPlayer` (sin `QAudioOutput`) decodifica y entrega float estéreo por un
  `QAudioBufferOutput` → `AudioEngine` (`audio_engine.py`) lo pasa al hilo de audio → `EqualizerFilter`
  (`equalizer.py`, 24 bandas, FIR de fase mínima por FFT) → `LevelMeter.feed` → `QAudioSink`.
  El sink vive en su propio `QThread` para que la música no se corte si la interfaz se bloquea.
  Volumen, dispositivo, pausa (`suspend`) y búsqueda pasan por `AudioEngine`, no por `QMediaPlayer`.
  Al buscar o cambiar de canción a mano, `Player` llama a `flush(posición)`; al pasar sola a la
  siguiente no (termina de sonar la anterior). Lo que se oye va ~100–200 ms por detrás de
  `QMediaPlayer.position()`: las letras usan `position - latency_ms()`.
- **Controles multimedia de Windows:** `media_controls.py` (`MediaControls`, creado en `main.py`)
  escucha las señales de `Player` y publica en SMTC; los botones del sistema llegan por señales en cola.
  El hilo de la interfaz es STA: **nunca llames a `.get()` de una operación WinRT ahí** (lanza
  `get() cannot block a single-threaded apartment`); hazlo en `QThreadPool`.
- **Preferencias:** `settings.py` → `OPTIONS` (opciones de texto) y `FLAGS` (interruptores).
  `AppSettings` las expone a QML; `Player` lee `QSettings` usando `FLAGS` como valor por defecto.
- **Metadatos:** todo pasa por `metadata.py`. Al arrancar, `Player._restore` lee las etiquetas con `TagCache`
  (`tag_cache.py`, `etiquetas.json` en la carpeta de datos): solo llama a `read_track` si el archivo es nuevo o cambió
  su tamaño o fecha. Si cambias lo que extrae `read_track`, sube `tag_cache.VERSION`.
- **Volumen analizado (ReplayGain sin etiquetas):** `loudness.py` mide cada canción como BS.1770 / EBU R128
  (filtro K por FFT, compuertas -70 LUFS y -10 LU) y la lleva a -18 LUFS. `LoudnessScanner` (`player.loudness`,
  botón en Configuración → Sonido) reparte las canciones a un **proceso hijo** y guarda cada ganancia en `TagCache`
  ("gains" en `etiquetas.json`, válida mientras el archivo no cambie). La ganancia de las etiquetas manda;
  la analizada solo se usa si no hay (`Player._audio_info_for`).
- **Marca:** las imágenes de `qml/images/` salen de la hoja `iconos/iconos.jpg` (JPG sin transparencia:
  el símbolo se recortó quitando el fondo por color). El símbolo sin fondo se ve lavado sobre claro:
  usa `AppLogo.qml`, que cambia al icono con cuadro en temas claros. `main.py` usa `QApplication`
  (no `QGuiApplication`) solo por la pantalla de carga (`QSplashScreen`).
- **Configuración en la interfaz:** `qml/SettingsView.qml` (pestañas: Personalización, Sonido, Biblioteca,
  Letras) + `SettingsCard` para agrupar; la pestaña Sonido vive en `qml/SoundSettings.qml`.
- **Vistas (`win.view` en `Main.qml`):** 0 Canciones, 1 Álbumes, 2 Letra (Ctrl+3) son pestañas;
  3 Playlists (Ctrl+P), 4 Estadísticas (Ctrl+4) y 5 Configuración son páginas del menú lateral, con flecha
  (`win.goBack()`: una playlist abierta desde la cuadrícula vuelve a ella; Favoritas, desde el menú, a la vista anterior).
  Abre playlists con `win.showPlaylist(clave)` ("" = cuadrícula). Las filas no tienen corazón: favoritas solo
  desde el menú de canción y el de «Sonando». Elegir una canción con el buscador escrito lo limpia (`SongsView.songChosen`). No hay vista de artistas: se quitó
  a propósito; los artistas solo aparecen en el top de Estadísticas (`split_artists` en `stats.py`). Usa `win.viewLyrics/viewPlaylists/viewStats/viewSettings`, no números.
- **Menú de canción:** uno solo para toda la ventana (`TrackMenu.qml`, `win.trackMenu.openFor(fila)`);
  la fila (`TrackRow`) recibe las acciones por señales. Para abrir diálogos de `Main.qml` desde otro
  archivo usa funciones de `win` (`openPlaylistDialog`, `showPlaylist`).
- **Trampas de QML vistas aquí:** dentro de un `MenuItem`, `menu` es su propia propiedad (el menú que lo
  contiene), no tu id: no llames `menu` al id de un `Menu`. En un popup, `ApplicationWindow.window`
  puede no llegar: pásale la ventana como propiedad. `QAudioDecoder.start()` retiene el GIL 20–100 ms: en un hilo de Python para la interfaz y el hilo de
  audio; por eso el análisis de volumen va en otro proceso (`main.py` llama a `freeze_support()`, y todo script
  que cree un `Player` y analice necesita `if __name__ == "__main__"`). Los glifos de `iconFont` son caracteres invisibles que se pierden al
  reescribir un archivo y no se pueden buscar: escríbelos como `""`. No llames `data` (ni `left`,
  `width`...) a una propiedad propia de un `Item`: `data` son sus hijos y la vista sale en blanco sin aviso.

## Versión Android (`android/`)

- **Mismo backend, otra interfaz:** `android/app/main.py` crea el mismo `Player` y carga `android/app/qml_android/`
  (estilo Material, táctil). Los módulos `.py` de la raíz se copian tal cual al compilar (salvo `main.py`,
  `media_controls.py`, `bench.py` y los tests): un cambio en el backend llega a las dos versiones. `themes.js`,
  `util.js` e `images/` también se copian de `qml/`. Iconos: fuente Material Icons por **ligadura**
  (`Icon { name: "play_arrow" }`), no glifos invisibles.
- **Java propio** (`android/app/java/`): `NomadaActivity` (permisos; va en el paquete `org.kivy.android` para
  saltarse el «pulsa otra vez para salir» de `PythonActivity`), `PlaybackService` (servicio en primer plano,
  notificación con controles, MediaSession, foco de audio, pausa al desconectar audífonos) y `Bridge`.
  Con el bootstrap `qt` de python-for-android **no hay pyjnius** (falta su `JNI_OnLoad`): Python y Java hablan por
  un socket local abstracto, un JSON por línea (`android_platform.py` ↔ `Bridge.java`).
- **Compilar:** solo desde Linux → Ubuntu 24.04 en WSL, usuario `builder` (buildozer no compila como root).
  Una vez: `wsl -d Ubuntu-24.04 -u root -- bash android/setup_wsl.sh`. Luego `.\android\build.ps1` (teléfono,
  arm64) o `.\android\build.ps1 x86_64` (emulador `Pixel_7` de Android Studio). APK en `dist_android/`.
  La versión sale de `Nomada.iss`.
- **Trampas vistas:** `pyside6-android-deploy` borra `.buildozer` (la caché, ~15 min) y `buildozer.spec` en cada
  llamada: `build.sh` solo la usa con `--init` (recetas y jars), aparta la caché y llama a buildozer con
  `android/buildozer.spec.in`. FFmpeg (`libavcodec.so`…) no va en `--load-local-libs`: el cargador de Qt le añade
  `_x86_64` y no arranca. No edites `build.sh` mientras corre (bash lo lee a medias): `build.ps1` ejecuta una copia.
  `wsl -- cmd` pasa por un shell que expande los `$` (también `$?`): usa `wsl -e bash -c '…'` o un script.
  python-for-android llama `arm64-v8a` a lo que las ruedas llaman `aarch64` (`P4A_ARCH` en `build.sh`).
- **Parches que hace `build.sh`** sobre su copia de python-for-android (`/opt/nomada-android/p4a`, mismo commit que
  fija PySide): `foregroundServiceType="mediaPlayback"` en el servicio (sin él Android 14+ cierra la app a los 5 s) y
  `android.app.background_running=true` en la actividad (sin él Qt congela el bucle de eventos en segundo plano:
  la música suena pero la notificación no responde y no pasa de canción).
- **Plugins de Qt:** la receta de PySide solo copia junto a las bibliotecas los de plataforma y multimedia. Los de
  imagen (JPEG de las carátulas) se quedan en `site-packages/PySide6/Qt/plugins/imageformats`: `main.py` añade esa
  carpeta (Qt busca `libplugins_*` en cada ruta, no en subcarpetas). **No añadas todas**: Qt carga plugins
  (posición, sensores) cuyo Java no está en el APK y aborta por JNI.
- **Páginas de 16 KB** (Android 15+, el emulador `Pixel_7` es `ps16k`): en las ruedas oficiales de PySide 6.12.0
  solo `shiboken6/Shiboken.abi3.so` está alineado a 4 KB y la app se cierra al abrir. `fix_shiboken_16k.sh` lo
  regenera con el generador de shiboken y lo compila con el NDK (`wheels/16k/`); `build.sh` lo usa solo. Para probar
  sin eso hay un emulador de 4 KB, `Nomada_4k` (Android 15).
- **Emulador:** arráncalo con `-gpu host` (la GPU real). Con `swiftshader`/`swangle` Qt Quick sale con triángulos
  rotos y fondos sin pintar: no es la app. Las capturas, con Bash (`adb exec-out screencap -p > f.png`); por
  PowerShell el PNG sale roto. Con la app en segundo plano, `adb shell cmd media_session dispatch next|pause|play`
  prueba la notificación entera (Java → socket → Python).
- **Los objetos Python que van a QML necesitan referencia** (o padre): `SearchFilterModel(...)` pasado directo a
  `setContextProperty` lo destruye el recolector y la lista sale vacía sin error.
- **Selectores de Android (carpeta, imagen):** `PythonActivity` sobrescribe `onActivityResult` sin pasárselo a Qt, y
  el `FolderDialog`/`FileDialog` de QML nunca recibía la elección. `NomadaActivity` lo reenvía con
  `NomadaQtResults` (en el paquete `org.qtproject.qt.android`, porque `QtNative.onActivityResult` no es público).
- **Biblioteca en Android:** solo las carpetas que elige el usuario (`win.chooseFolder()`); no hay carpetas por
  defecto. Las primeras versiones añadían Music y Download: `android_platform._ensure_folders` las quita una vez.
- Qt 6.12 ya aplica los márgenes del sistema (barra de estado, gestos) a las páginas: no los sumes otra vez; solo
  los popups (la hoja de menú) usan `win.bottomInset`. La tecla atrás llega como `Shortcut { sequence: "Back" }`.
- **Probar la interfaz sin el emulador:** carga `qml_android/Main.qml` en el escritorio con estilo Material, la
  fuente de iconos y un `platform` falso (propiedades `permission`, `permissionKnown`; slots `moveToBack`,
  `folderFromUrl`). Pilla los errores de QML en segundos; el emulador, en minutos. La lógica de Android que corre
  en el escritorio (carpetas del selector → rutas) se prueba con `android/test_android.py`.

## Reglas de rendimiento

Mide antes y después con `bench.py` (usa la biblioteca real guardada en QSettings, 1468 canciones):

```bash
.venv/Scripts/python.exe bench.py
```

| Ruta caliente | Medido (2026-11-21) | Presupuesto |
|---|---|---|
| Leer etiquetas al arrancar (`TagCache`, caché llena) | 47 ms (2026-11-29); sin caché 0,9–1,5 s | < 100 ms |
| Buscador, por tecla (`SearchFilterModel`) | 4,6–9,9 ms | < 16 ms (un fotograma) |
| Reconstruir álbumes (`AlbumModel.rebuild`) | 11–15 ms | < 16 ms |
| Estadísticas, `summary()` al abrir la vista | 30 días: 7 ms; «Siempre» con 20 000 escuchas: ~100 ms | ~50 ms (pasarla a un hilo si crece) |
| Medidor, por bloque de audio (~96 ms) | 0,1 ms (2026-11-28, con numpy) | < 2 ms |
| Ecualizador, por bloque de audio (~96 ms) | 0,3 ms (2026-11-28) | < 2 ms (hilo de audio) |
| Analizar volumen, por canción (proceso hijo) | ~1 s (0,5 decodificar + 0,3 FFT) (2026-11-29) | sin pausas > 30 ms en la interfaz |

1. **Abre cada archivo de audio una sola vez.** Reutiliza el objeto de mutagen (patrón `_cover_from`).
   Nada nuevo por canción en el arranque sin medirlo: multiplica por el tamaño de la biblioteca.
2. **Lo que corre por tecla, por fotograma o por bloque de audio no recalcula lo que no cambia:**
   precalcula o memoriza (como `normalize` con `lru_cache`).
3. **Lo costoso solo mientras se ve:** el medidor se activa con `active` cuando la pestaña Sonido está
   visible; el blur en vivo (`MultiEffect` + `ShaderEffectSource`) solo mientras su diálogo está abierto.
4. **No bloquees el hilo de la interfaz** con trabajo largo (lectura de muchos archivos, red):
   si algo nuevo pasa de ~50 ms, muévelo a un hilo (`QThreadPool`) o divídelo.
5. **Verifica cada optimización comparando versión vieja y nueva intercaladas** (la máquina tiene
   mucho ruido entre corridas: hasta ×2). Si no supera la variación, se revierte. Anótala abajo.

## Registro de optimizaciones

| Idea | Antes → después | Veredicto | Por qué |
|---|---|---|---|
| `read_track` reutiliza el archivo abierto para saber si hay carátula | 2,2–2,3 s → 1,2 s | mantenida | Se abría cada archivo dos veces |
| `normalize()` con `lru_cache` en el buscador | mediana 9,8 → 4,95 ms por tecla | mantenida | Normalizaba 1468 textos en cada tecla |
| Estadísticas «Siempre» sin el índice de fecha (`+played_at`) | 326 → ~100 ms (20 000 escuchas) | mantenida | Recorrer el índice entero salta por la tabla |
| Caché en disco de etiquetas por ruta + tamaño + fecha (`tag_cache.py`) | mediana 915 → 48 ms (5 rondas intercaladas); `Player()` 1078 → ~140 ms | mantenida | El grafo: `read_track` en `_restore`, en el hilo de la interfaz, abría los 1468 archivos en cada arranque |
| Análisis de volumen en un proceso hijo en vez de un hilo | pausas de la interfaz: 9 de >30 ms (máx. 371) en 15 s → 0 (máx. 12 ms) | mantenida | `QAudioDecoder.start()` retiene el GIL |
| Filtro K por FFT: tramas de 1 s, por canal y en float64 | ~2 → ~1 s por canción | mantenida | La FFT en float32 o con canales intercalados era más lenta aquí |
| Abrir el archivo una sola vez en `_load` (info + letra) | ~0,5 ms por cambio de canción | descartada | Por debajo del ruido; no compensa el cambio |

## Cómo verificar cambios

- Lógica: `test_audio.py` (ReplayGain, empalme del crossfade) y `test_library.py` (carpetas, cola,
  playlists, favoritas, estadísticas, caché de etiquetas y de volumen, color). `test_audio.py` también comprueba
  el medidor de volumen con la señal de EBU Tech 3341 (seno de 1 kHz a -23 dBFS = -23 LUFS). Son scripts con `assert`: `.venv/Scripts/python.exe test_library.py`.
- Interfaz: no hay tests de QML. Para «pulsar» un `MenuItem` desde Python, `QMetaObject.invokeMethod`
  devuelve False en PySide: evalúa `QQmlExpression(QQmlEngine.contextForObject(item), item, "triggered()")`. Lanza la app con un script que cargue `qml/Main.qml`, conecte
  `engine.warnings` y guarde capturas con `win.grabWindow()`; revisa las capturas.
- Audio: las pruebas del motor van con `player.muted = True` (el sink sigue consumiendo al ritmo real).
- Pruebas que guardan ajustes: usa un almacén aparte (`setOrganizationName("NomadaTest")`) y bórralo
  al final. No toques los ajustes reales del usuario; si cambias el volumen para probar, restáuralo.
- Empaquetado: `python -m PyInstaller --noconfirm --clean --name Nomada --windowed --add-data "qml;qml" main.py`
  y luego `ISCC Nomada.iss` (Inno Setup en `%LOCALAPPDATA%\Programs\Inno Setup 6`).
  **No uses `--icon`:** incrustar el icono cambia la huella del .exe y Smart App Control lo bloquea
  (sin él conserva la del lanzador de PyInstaller y arranca; comprobado el 2026-11-27). El logo llega
  igual a la ventana (`setWindowIcon`) y a los accesos directos (`nomada.ico` en `Nomada.iss`).
  El instalador de Inno puede bloquearse según la versión, con o sin icono: pruébalo antes de publicar.
