# Nómada

Nómada es un reproductor de música de escritorio hecho con Python, PySide6 y QML. En Windows 11 usa el estilo nativo Fluent (WinUI 3).

## Características

- **Biblioteca**: vista de canciones y vista de álbumes (agrupados por carpeta y etiquetas).
- **Buscador**: filtra canciones o álbumes mientras escribes, sin importar mayúsculas ni acentos ("cancion" encuentra "Canción").
- **Carátulas**: muestra las portadas incluidas dentro de los archivos de audio. En las vistas Canciones y Letra, la portada de lo que suena aparece difuminada de fondo.
- **Letras**: lee archivos `.lrc` junto a la canción o letras incluidas en el archivo. Si están sincronizadas, la línea actual se resalta mientras suena. Haz clic en la portada del panel de reproducción para ver la letra ahí mismo, y en la miniatura para volver a la portada.
- **Mini reproductor**: una ventana pequeña que flota sobre las demás (`Ctrl + M`, desde el menú lateral o desde Configuración → Personalización).
- **Integración con Windows**: las teclas multimedia del teclado controlan Nómada aunque la ventana no esté a la vista, y la canción aparece en el panel de medios de Windows (junto al volumen) con título, artista, carátula y barra de posición.
- **Playlists y favoritas**: playlists con nombre e imagen propia (o un mosaico con las carátulas) y una lista de favoritas.
- **Cola** («A continuación»): pon canciones a continuación o al final de la cola, en un panel lateral.
- **Estadísticas**: minutos escuchados y lo más escuchado (canciones, álbumes y artistas), guardado solo en tu equipo.
- **Información técnica**: formato, códec, calidad, tamaño y ubicación de cada pista.
- **Modos de reproducción**: aleatorio, repetir todo y repetir una.
- **Arrastrar y soltar**: suelta archivos o carpetas sobre la ventana para agregarlos.
- **"Abrir con…"**: acepta archivos pasados por línea de comandos.
- **Memoria**: guarda al momento la lista, la pista actual, el volumen y los modos de reproducción, así que no se pierde nada aunque la aplicación se cierre de golpe. Opcionalmente (Configuración → Sonido) sigue en el segundo donde se quedó y empieza a sonar sola al abrir.
- **Configuración**: página propia con cuatro pestañas:
  - **Personalización**: tema de la aplicación, visualizador y botón para abrir el mini reproductor.
  - **Sonido**: dispositivo de salida (audífonos, bocinas, monitor… o el predeterminado de Windows), ecualizador de 24 bandas, crossfade, volumen igualado (ReplayGain o análisis propio), balance, temporizador de apagado, medidor de intensidad de los canales y calidad del audio que suena.
  - **Biblioteca**: carpetas de música que Nómada revisa al abrirse.
  - **Letras**: tamaño, alineación y posición de la letra, con vista previa.
- **Pantalla de carga**: al abrir muestra el logo mientras lee la biblioteca, y se cierra sola en cuanto aparece la ventana.
- **Temas**: siete temas oscuros (Naranja y negro, Midnight, Forest, Sunset, Arctic, Burgundy y Monochrome) "Sistema", que sigue el modo claro u oscuro y el color de acento de Windows, y "Dinámico", que toma el color de la portada que suena.

Formatos admitidos: MP3, FLAC, OGG, OGA, Opus, M4A, MP4, AAC, WAV, WMA y AIFF.

## Novedades

### 1.3.0
**Sonido**
- Ecualizador gráfico de 24 bandas con preamplificación y presets (Rock, Pop, Voces, Electrónica, Acústica, Volumen bajo de noche…).
- Visualizador: analizador de espectro de 32 bandas al estilo de la pantalla fluorescente de un minicomponente de los 90, con marcas de pico, en un panel al pie de Canciones, Álbumes y Letra (arrastra su borde para cambiar la altura; se oculta en Configuración → Personalización).
  También se abre en su propia ventana (Ctrl+5 o doble clic sobre él): se puede llevar a otro monitor, agrandar, dejar siempre visible o poner a pantalla completa (F11 o doble clic).
  Ocho combinaciones de colores, todas en tres zonas como un medidor LED (Fluorescente, Fósforo, LED, Semáforo —verde, amarillo y rojo en el límite—, Hielo, Atardecer, Aguja de VU y «Del tema», que sigue al color de la app o de la portada): en Configuración → Personalización, con el clic derecho sobre el visualizador o con la tecla C en su ventana.
- Fundido entre canciones (crossfade) de 2 a 12 segundos, o **al ritmo**: iguala el tempo de las dos canciones y hace coincidir sus compases.
- Volumen igualado entre canciones: usa las etiquetas ReplayGain y, en las que no las tienen, Nómada puede analizar el volumen de toda la biblioteca.
- Balance entre los canales izquierdo y derecho.
- Temporizador de apagado: pausa la música a los 15, 30, 45, 60 o 90 minutos.
- La música ya no se corta aunque la ventana esté ocupada.

**Biblioteca**
- Carpetas de música: Nómada las revisa al abrirse y añade o quita solo las canciones que aparecen o se borran.
- Playlists con nombre e imagen propia (o un mosaico con las carátulas de sus canciones) (`Ctrl + P`).
- Favoritas, desde el menú de la canción o desde el panel de reproducción.
- Cola de reproducción («A continuación») en un panel lateral (`Ctrl + Q`).
- Menú de canción con clic derecho o con el botón «⋯».

**Estadísticas**
- Cuánto escuchas y qué: minutos por día (por mes en «Siempre») y lo más escuchado (canciones, álbumes y artistas) de los últimos 7 o 30 días o de siempre (`Ctrl + 4`). Se guardan solo en tu equipo y se pueden desactivar o borrar.

**Interfaz**
- Tema «Dinámico», que toma el color de la portada que está sonando.
- Nueva pestaña Biblioteca en Configuración.
- Atajos `Ctrl + ,` (Configuración) y `Esc` (volver); las pestañas muestran su atajo al pasar el ratón.

**Rendimiento**
- Arranque más rápido: las etiquetas de las canciones se guardan en caché y no se vuelven a leer si el archivo no cambió.

### 1.2.0
- Logo propio: en la ventana, la barra de tareas, los accesos del menú Inicio y del escritorio, el instalador, el menú lateral y la biblioteca vacía.
- Pantalla de carga al abrir, mientras se lee la biblioteca.

### 1.1.0
- Integración con Windows: teclas multimedia y panel de medios con título, artista, carátula y barra de posición.
- Letra dentro del panel de reproducción al hacer clic en la portada.
- Portada difuminada de fondo también en la vista Canciones.
- Atajo `Ctrl + M` para el mini reproductor.
- Guardado al momento de la lista, la pista y los ajustes.
- Buscador más rápido.

## Descargar (Windows)

En la página de [Releases](https://github.com/gimi34/Nomada/releases) hay dos opciones:

| Archivo | Qué es |
| --- | --- |
| `NomadaSetup-<versión>.exe` | Instalador: crea el acceso en el menú Inicio y aparece en *Aplicaciones instaladas*. |
| `Nomada-<versión>-windows.zip` | Versión portable: no se instala, se usa desde cualquier carpeta o un USB. |

### Instalador

Ejecuta `NomadaSetup-<versión>.exe` y sigue los pasos. No pide permisos de administrador si eliges instalar solo para tu usuario. Para actualizar, instala la versión nueva encima de la anterior: no hace falta desinstalar.

Si el instalador no arranca en tu equipo (ver [Si Windows lo bloquea](#si-windows-lo-bloquea)), usa la versión portable.

### Versión portable

1. **Descomprime el zip**: clic derecho sobre `Nomada-<versión>-windows.zip` → *Extraer todo…* y elige una carpeta (Documentos, el escritorio, un USB…). No lo abras desde dentro del zip: el programa necesita todos sus archivos al lado.
2. Abre la carpeta `Nomada` que se crea al extraer.
3. Haz doble clic en **`Nomada.exe`**. La carpeta `_internal` que está junto a él tiene que quedarse ahí: contiene todo lo que el programa necesita.

Para abrirlo más cómodo, crea un acceso directo: clic derecho en `Nomada.exe` → *Mostrar más opciones* → *Enviar a* → *Escritorio (crear acceso directo)*. No muevas el `.exe` solo fuera de su carpeta.

En el Explorador, `Nomada.exe` se ve con un icono genérico (ver [por qué](#crear-el-instalador-y-la-versión-portable)); al abrirlo, la ventana y la barra de tareas muestran el logo de Nómada.

Para quitarla, borra la carpeta. Ten en cuenta que los ajustes y la lista no se guardan en esa carpeta, sino en el registro de Windows (ver [Datos guardados](#datos-guardados)). Por eso la versión portable y la instalada comparten configuración en el mismo equipo, y en otra computadora empieza con la lista vacía.

### Si Windows lo bloquea

Nómada no está firmado digitalmente, así que Windows puede desconfiar de un archivo descargado:

- **"Windows protegió su PC"** (SmartScreen): pulsa *Más información* → *Ejecutar de todas formas*.
- **Zip descargado**: antes de extraerlo, clic derecho → *Propiedades* → marca **Desbloquear** → *Aceptar*.
- **Control inteligente de aplicaciones** (Smart App Control): si está activado, bloquea los programas sin firma y no admite excepciones por programa. El instalador puede quedar bloqueado; la **versión portable** suele funcionar. Si tampoco arranca, usa Nómada desde el código fuente (ver abajo), que se ejecuta con el `python.exe` oficial, que sí está firmado.

## Ejecutar desde el código fuente

### Requisitos

- Python 3.10 o superior
- [PySide6](https://pypi.org/project/PySide6/) 6.8 o superior
- [mutagen](https://pypi.org/project/mutagen/) 1.47 o superior
- [numpy](https://pypi.org/project/numpy/) 2 o superior
- [winrt](https://pypi.org/project/winrt-runtime/) 3 o superior (solo Windows: teclas multimedia y panel de medios; se instala solo con `requirements.txt`)

### Instalación

```powershell
python -m venv .venv
.venv\Scripts\Activate.ps1
pip install -r requirements.txt
```

### Uso

```powershell
python main.py
```

También puedes abrir archivos o carpetas directamente:

```powershell
python main.py "C:\Música\canción.mp3" "C:\Música\Álbum"
```

Para abrirlo sin ventana de consola, usa `pythonw main.py`.

## Atajos de teclado

| Atajo | Acción |
| --- | --- |
| `Espacio` | Reproducir / pausar |
| `Ctrl + →` / `Ctrl + ←` | Siguiente / anterior |
| `→` / `←` | Adelantar / retroceder 5 segundos |
| `Ctrl + ↑` / `Ctrl + ↓` | Subir / bajar volumen |
| `M` | Silenciar |
| `Ctrl + F` | Buscar |
| `Ctrl + 1` | Canciones |
| `Ctrl + 2` | Álbumes |
| `Ctrl + 3` | Letra |
| `Ctrl + 4` | Estadísticas |
| `Ctrl + P` | Playlists |
| `Ctrl + Q` | Abrir / cerrar la cola |
| `Ctrl + I` | Información de la pista |
| `Ctrl + M` | Abrir / cerrar el mini reproductor |
| `Ctrl + ,` | Abrir / cerrar Configuración |
| `Esc` | Volver (desde Playlists, Estadísticas o Configuración) |
| `Ctrl + O` | Agregar archivos |

Las teclas multimedia del teclado (reproducir, pausar, siguiente, anterior) funcionan aunque Nómada esté minimizado o en segundo plano.

## Crear el instalador y la versión portable

Con el entorno instalado (ver arriba) y [Inno Setup 6](https://jrsoftware.org/isinfo.php):

1. Cambia el número de versión en la línea `#define AppVersion` de `Nomada.iss`.
2. Genera el programa con PyInstaller (queda en `dist\Nomada`):

   ```powershell
   python -m pip install pyinstaller
   python -m PyInstaller --noconfirm --clean --name Nomada --windowed --add-data "qml;qml" main.py
   ```

   No añadas `--icon`: incrustar el icono en el `.exe` cambia su huella y el Control inteligente de aplicaciones de Windows lo bloquea. El logo llega igual a la ventana (lo pone la app al arrancar) y a los accesos directos (el instalador copia `iconos\nomada.ico` y los apunta a él).

3. Genera el instalador (queda en `dist\NomadaSetup-<versión>.exe`). Pruébalo antes de publicar: el Control inteligente de aplicaciones puede bloquear unas versiones y otras no.

   ```powershell
   & "$env:LOCALAPPDATA\Programs\Inno Setup 6\ISCC.exe" Nomada.iss
   ```

4. Genera la versión portable:

   ```powershell
   Compress-Archive -Path dist\Nomada -DestinationPath dist\Nomada-<versión>-windows.zip -Force
   ```

## Estructura del proyecto

```
main.py            Punto de entrada: pantalla de carga, icono y carga de la interfaz QML
player.py          Lógica de reproducción, cola, modos y persistencia
playlist.py        Modelo de la lista de canciones
albums.py          Modelo de álbumes
search.py          Filtro del buscador (sin mayúsculas ni acentos)
metadata.py        Lectura de etiquetas, carátulas, letras e información técnica (mutagen)
covers.py          Proveedor de carátulas para QML (image://cover/…)
levels.py          Medidor de intensidad de los canales izquierdo y derecho
spectrum.py        Analizador de espectro de 32 bandas para el visualizador
audio_engine.py    Salida de audio en su propio hilo (volumen, dispositivo, pausa, búsqueda)
equalizer.py       Ecualizador de 24 bandas
crossfade.py       Fundido entre canciones
automix.py         Mezcla al ritmo (plan, estirado de tempo, proceso hijo)
rhythm.py          Detección de tempo, pulsos y compases
loudness.py        Análisis de volumen (EBU R128) en un proceso aparte
sleep_timer.py     Temporizador de apagado
library.py         Carpetas de música: escaneo y vigilancia de cambios
tag_cache.py       Caché en disco de las etiquetas (arranque rápido)
playlists.py       Playlists (playlists.json) y sus imágenes
favorites.py       Favoritas
up_next.py         Cola de reproducción («A continuación»)
stats.py           Estadísticas de escucha (SQLite)
dynamic_color.py   Color del tema «Dinámico» a partir de la portada
media_controls.py  Teclas multimedia y panel de medios de Windows
settings.py        Preferencias de la aplicación (tema, sonido, letras)
bench.py           Mide el rendimiento (arranque, buscador, álbumes, medidor) con tu biblioteca
test_library.py    Pruebas de biblioteca, cola, playlists, favoritas, estadísticas y cachés
test_audio.py      Pruebas de audio (ReplayGain, crossfade, medidor de volumen)
Nomada.iss         Script del instalador (Inno Setup)
qml/               Interfaz de usuario
qml/images/        Icono, símbolo y pantalla de carga (recortados de iconos/iconos.jpg)
qml/AppLogo.qml    Símbolo de Nómada; en temas claros, con su cuadro oscuro
iconos/            Hoja de iconos original y nomada.ico (instalador y accesos directos)
```

## Datos guardados

Las preferencias y la lista se guardan con `QSettings`. En Windows quedan en el registro, en
`HKEY_CURRENT_USER\Software\Nomada\Nomada`, no en la carpeta del programa. Lo comparten la
versión instalada, la portable y la del código fuente.

El resto va en `%APPDATA%\Nomada\Nomada`:

| Archivo | Qué guarda |
| --- | --- |
| `playlists.json` | Las playlists |
| `portadas-playlists\` | Las imágenes elegidas para las playlists |
| `etiquetas.json` | Caché de etiquetas y del volumen analizado (se puede borrar: se vuelve a crear) |
| `estadisticas.sqlite` | Las estadísticas de escucha |
