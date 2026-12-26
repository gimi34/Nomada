# Nómada

Nómada es un reproductor de música de escritorio hecho con Python, PySide6 y QML. En Windows 11 usa el estilo nativo Fluent (WinUI 3).

## Características

- **Biblioteca**: vista de canciones y vista de álbumes (agrupados por su etiqueta de álbum). Las canciones sin esa etiqueta no forman álbumes inventados (ni por carpeta ni «Desconocido»): van a «Sin clasificar», al final de Álbumes, con el nombre del archivo como título si no tienen otro. Si ninguna canción forma un álbum, la pestaña no se muestra.
- **Buscador**: filtra canciones o álbumes mientras escribes, sin importar mayúsculas ni acentos ("cancion" encuentra "Canción").
- **Carátulas**: muestra las portadas incluidas dentro de los archivos de audio. En las vistas Canciones y Letra, la portada de lo que suena aparece difuminada de fondo.
- **Letras**: lee archivos `.lrc` junto a la canción o letras incluidas en el archivo. Si están sincronizadas, la línea actual se resalta mientras suena. En la ventana normal, haz clic en la portada del panel de reproducción para ver la letra ahí mismo, y en la miniatura para volver a la portada (en pantalla completa, con el botón de letra o `Ctrl + 3`).
- **Mini reproductor**: una ventana pequeña que flota sobre las demás (`Ctrl + M`, o desde el menú lateral). Tiene portada, aleatorio, anterior, reproducir, siguiente, repetir, favorita y silenciar (con la rueda del ratón encima sube o baja el volumen), y una barra de progreso en la que se puede hacer clic o arrastrar para saltar.
- **Pantalla completa**: el panel de reproducción en toda la pantalla, con el visualizador de fondo en la parte de abajo (`F11`, el botón de la esquina del panel o el menú lateral; `Esc` para salir). El visualizador se muestra u oculta con el botón de la esquina, y con clic derecho se cambian sus colores. Si la canción tiene letra sincronizada, aparece a la derecha de la portada (una letra sin tiempos no se muestra ahí, como si no tuviera; el botón de letra o `Ctrl + 3` la ocultan), y mientras suena los controles y el cursor se ocultan tras 3 segundos sin mover el ratón y la portada queda centrada (las dos cosas se desactivan en Configuración → General).
- **Integración con Windows**: las teclas multimedia del teclado controlan Nómada aunque la ventana no esté a la vista, y la canción aparece en el panel de medios de Windows (junto al volumen) con título, artista, carátula y barra de posición.
- **Navidrome**: conecta Nómada a tu servidor [Navidrome](https://www.navidrome.org/) (o cualquiera compatible con la API de Subsonic) en Configuración → Biblioteca y sus canciones entran en la lista junto a las de tus carpetas, sonando por streaming en calidad original sin descargarlas. Funcionan como las locales: álbumes, búsqueda, favoritas, playlists, cola, estadísticas, crossfade, ecualizador y visualizador; la carátula, la letra (sincronizada si el servidor la tiene) y el ReplayGain vienen del servidor. Al abrir, la lista aparece al momento y se sincroniza en segundo plano (entran las nuevas, salen las borradas). La contraseña no se guarda: solo el token de la API. Cada perfil tiene su propio servidor.
- **Playlists y favoritas**: playlists con nombre e imagen propia (o un mosaico con las carátulas) y una lista de favoritas. Se importan y exportan como archivos M3U / M3U8 para usarlas en otros reproductores.
- **Playlists automáticas**: «Más escuchadas», «Agregadas recientemente», «Nunca escuchadas» y «Olvidadas» (las que escuchaste varias veces y llevan más de 30 días sin sonar). Se arman solas con tus estadísticas (no en los perfiles de tipo Podcast).
- **Cola** («A continuación»): pon canciones a continuación o al final de la cola, en un panel lateral, y guárdala como playlist.
- **Estadísticas**: minutos escuchados y lo más escuchado (canciones, álbumes y artistas), guardado solo en tu equipo. «Tu resumen» muestra cada mes o cada año: la canción del periodo, lo más escuchado, el día con más música, cuándo escuchas más y la racha más larga.
- **Historial**: lo que sonó, día por día y con la hora (`Ctrl + H`); doble clic para volver a ponerlo.
- **Temporizador de apagado**: el botón de la luna en el reproductor (o Configuración → Sonido) pausa la música al cabo de 15 a 90 minutos.
- **Bandeja del sistema**: el icono de Nómada junto al reloj muestra la ventana, pausa con clic en la rueda y tiene los controles en el clic derecho. Al cerrar la ventana Nómada sigue sonando ahí (se cambia en Configuración → General); para salir, clic derecho → Salir.
- **Información técnica**: formato, códec, calidad, tamaño y ubicación de cada pista.
- **Modos de reproducción**: aleatorio, repetir todo y repetir una.
- **Arrastrar y soltar**: suelta archivos o carpetas sobre la ventana para agregarlos.
- **"Abrir con…"**: acepta archivos pasados por línea de comandos.
- **Memoria**: guarda al momento la lista, la pista actual, el volumen y los modos de reproducción, así que no se pierde nada aunque la aplicación se cierre de golpe. Opcionalmente (Configuración → General) sigue en el segundo donde se quedó y empieza a sonar sola al abrir.
- **Perfiles**: «Normal» para música y «Podcast» para programas y grabaciones, cada uno con su biblioteca y sus ajustes. Se cambia sin reiniciar desde el menú lateral (`Ctrl + Shift + P`) o Configuración → Perfiles, donde también se eligen las secciones que muestra cada perfil (Álbumes y Letra). Se pueden crear perfiles propios (de tipo Música o Podcast, con las carpetas actuales u otra), duplicarlos, renombrarlos, eliminarlos, exportarlos e importarlos como JSON (solo nombre, tipo y ajustes: ni rutas ni listas) y restaurar sus valores. Normal y Podcast se pueden renombrar y restaurar, pero no eliminar. En Configuración → General se elige con qué perfil empieza Nómada (por defecto, el último usado).
- **Podcast**: lista de episodios con su ubicación, progreso y marca de «Escuchado»; cada episodio sigue donde se quedó; velocidad de 0,75x a 2x sin cambiar el tono de la voz; botones para retroceder 15 s y avanzar 30 s. **Temporadas** sin necesitar etiquetas: por defecto, cada carpeta con episodios es una temporada. Como opción (Configuración › Perfiles › Agrupar por), la temporada sale de lo que dice el nombre («T3», «S03E05», «Temporada 3») o de la subcarpeta, y los que no la dicen quedan en «Sin temporada». En los dos modos, «EP.27» ordena los episodios y «Mover a temporada…» asigna una a mano (Nómada lo recuerda sin tocar el archivo). Cada temporada tiene «Continuar», que sigue por el primer episodio sin terminar.
- **Configuración**: página propia con seis pestañas; cada ajuste está en un solo sitio:
  - **General**: al abrir (perfil con el que empieza, continuar donde se quedó, reproducir sola) y ventana (seguir en la bandeja al cerrar; en pantalla completa, letra junto a la portada y ocultar los controles), con los atajos del mini reproductor, la pantalla completa y el visualizador.
  - **Apariencia**: tema, estilo de portada (cuadrada, vinilo o CD, con colores a juego, giro del disco y animación al abrir), visualizador (mostrarlo y sus colores) y letra (tamaño, alineación y posición, con vista previa).
  - **Reproducción**: crossfade (o velocidad, en Podcast), volumen igualado (ReplayGain o análisis propio), balance y temporizador de apagado.
  - **Sonido**: dispositivo de salida (audífonos, bocinas, monitor… o el predeterminado de Windows), ecualizador de 24 bandas, ecualizador paramétrico (corrige tus audífonos: busca tu modelo entre las 8850 mediciones de [AutoEQ](https://github.com/jaakkopasanen/AutoEq) que trae incluidas; con presets, e importa y exporta archivos de Equalizer APO), crossfeed para auriculares, limitador True Peak y lo que suena (calidad del audio e intensidad de los canales).
  - **Biblioteca**: carpetas de música, servidor Navidrome, estadísticas de escucha (guardarlas y mostrarlas en el menú) y vaciar la biblioteca.
  - **Perfiles**: cambiar, crear, duplicar, renombrar, exportar, importar, restaurar y eliminar perfiles, y las secciones que muestra cada uno.
- **Vinilo o CD**: en Configuración → Apariencia → Portada, toda la música puede verse como vinilos o como CD (o con la portada cuadrada de siempre). En el panel de reproducción, la pantalla completa y el mini reproductor, la portada es un vinilo (la portada como etiqueta central, con surcos y brillo) o un CD (impresa en el disco, con el centro transparente y el reflejo tornasol); gira mientras suena y frena poco a poco al pausar. El vinilo lleva el brazo del tocadiscos: se apoya al reproducir, avanza hacia el centro a medida que avanza la canción y se levanta al pausar (en el mini reproductor, solo el disco). En la lista de Canciones cada miniatura es un disco pequeño, y el de la que suena gira. Álbumes y playlists se ven como fundas de vinilo o cajas de CD con el disco asomando (sale un poco más al pasar el ratón y gira si suena). Al abrir uno, el estuche se abre como un libro: la tapa gira sobre la bisagra y queda a la izquierda con la portada en grande, y a la derecha está el interior con las canciones impresas sobre la portada difuminada: en el vinilo (funda doble), en Lado A y Lado B repartidas por duración, con la marca redonda del disco; en el CD (caja abierta, con el librillo en la tapa), numeradas, con los lomos del color del tema a los lados. El disco sale por la derecha (un clic en él reproduce o pausa); al tocar la portada, el disco vuelve a entrar y el estuche se cierra (queda cerrado en el centro; otro toque lo abre). Los álbumes de varios discos (según el número de disco de las etiquetas) se imprimen por disco: «Disco 1», «Disco 2» en el CD, y Lados A y B, C y D en el vinilo. Por defecto el estuche aparece abierto al instante; con «Animar al abrir», la caja o la funda se abren poco a poco y el disco sale despacio, y cada canción se reproduce con doble clic y tiene su menú con el clic derecho. En Podcast y en «Sin clasificar» se mantiene la lista normal. Con «Colores a juego», cada estilo recuerda su tema: el vinilo empieza con Tocadiscos (cartón y papel envejecido) y el CD con Disco compacto (plateado y violeta tornasol), pero si eliges otro tema con ese estilo se queda para él; al volver a la portada cuadrada vuelve el tuyo. Cada perfil guarda su estilo.
- **Pantalla de carga**: al abrir muestra el logo mientras lee la biblioteca, y se cierra sola en cuanto aparece la ventana.
- **Temas**: 47 temas (33 oscuros y 14 claros, definidos en `qml/themes.js`); en Configuración se ven unos pocos y el resto en «Todos los temas». Además, "Sistema", que sigue el modo claro u oscuro y el color de acento de Windows, y "Dinámico", que toma de la portada que suena el tono del fondo (el que más superficie ocupa) y el acento (su color vivo); una portada en blanco y negro da un tema gris.

Formatos admitidos: MP3, FLAC, OGG, OGA, Opus, M4A, MP4, AAC, WAV, WMA y AIFF.

## Novedades

### 1.3.0
**Sonido**
- Ecualizador gráfico de 24 bandas con preamplificación y presets (Rock, Pop, Voces, Electrónica, Acústica, Volumen bajo de noche…).
- Visualizador: analizador de espectro de 32 bandas al estilo de la pantalla fluorescente de un minicomponente de los 90, con marcas de pico, en un panel al pie de Canciones, Álbumes y Letra (arrastra su borde para cambiar la altura; se oculta en Configuración → Apariencia).
  También se abre en su propia ventana (Ctrl+5 o doble clic sobre él): se puede llevar a otro monitor, agrandar, dejar siempre visible o poner a pantalla completa (F11 o doble clic).
  Ocho combinaciones de colores, todas en tres zonas como un medidor LED (Fluorescente, Fósforo, LED, Semáforo —verde, amarillo y rojo en el límite—, Hielo, Atardecer, Aguja de VU y «Del tema», que sigue al color de la app o de la portada): en Configuración → Apariencia, con el clic derecho sobre el visualizador o con la tecla C en su ventana.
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
| `Ctrl + H` | Historial |
| `Ctrl + P` | Playlists |
| `Ctrl + Shift + P` | Cambiar de perfil |
| `Ctrl + Q` | Abrir / cerrar la cola |
| `Ctrl + I` | Información de la pista |
| `Ctrl + M` | Abrir / cerrar el mini reproductor |
| `F11` | Pantalla completa de reproducción (`Esc` para salir) |
| `Ctrl + ,` | Abrir / cerrar Configuración |
| `Esc` | Volver (desde Playlists, Estadísticas, Historial o Configuración) |
| `Ctrl + O` | Agregar archivos |

Las teclas multimedia del teclado (reproducir, pausar, siguiente, anterior) funcionan aunque Nómada esté minimizado o en segundo plano.

## Crear el instalador y la versión portable

Con el entorno instalado (ver arriba) y [Inno Setup 6](https://jrsoftware.org/isinfo.php):

1. Cambia el número de versión en la línea `#define AppVersion` de `Nomada.iss`.
2. Genera el programa con PyInstaller (queda en `dist\Nomada`):

   ```powershell
   python -m pip install pyinstaller
   python -m PyInstaller --noconfirm --clean --name Nomada --windowed --add-data "qml;qml" --add-data "autoeq.txt;." main.py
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
albums.py          Modelo de álbumes y lista «Sin clasificar»
search.py          Filtro del buscador (sin mayúsculas ni acentos)
metadata.py        Lectura de etiquetas, carátulas, letras e información técnica (mutagen)
covers.py          Proveedor de carátulas para QML (image://cover/…)
levels.py          Medidor de intensidad de los canales izquierdo y derecho
spectrum.py        Analizador de espectro de 32 bandas para el visualizador
audio_engine.py    Salida de audio en su propio hilo (volumen, dispositivo, pausa, búsqueda)
equalizer.py       Ecualizador de 24 bandas y el filtro de audio de los dos ecualizadores
parametric.py      Ecualizador paramétrico: filtros, presets y archivos de Equalizer APO / AutoEQ
autoeq.py          Búsqueda en los perfiles de audífonos incluidos (autoeq.txt, de AutoEQ, licencia MIT)
update_autoeq.py   Actualiza autoeq.txt con los perfiles nuevos de AutoEQ (necesita git e internet)
crossfeed.py       Crossfeed para auriculares
stage.py           Lo común del crossfeed y el limitador: interruptor, controles y guardado en el perfil
limiter.py         Limitador True Peak, el último de la cadena de audio
crossfade.py       Fundido entre canciones
automix.py         Mezcla al ritmo (plan, estirado de tempo, proceso hijo)
rhythm.py          Detección de tempo, pulsos y compases
loudness.py        Análisis de volumen (EBU R128) en un proceso aparte
decoding.py        Decodificar sin Qt cuando la plataforma lo hace (Android: MediaCodec) y cambio de frecuencia
sleep_timer.py     Temporizador de apagado
library.py         Carpetas de música: escaneo y vigilancia de cambios
tag_cache.py       Caché en disco de las etiquetas (arranque rápido)
playlists.py       Playlists (playlists.json) y sus imágenes
favorites.py       Favoritas
up_next.py         Cola de reproducción («A continuación»)
stats.py           Estadísticas de escucha (SQLite)
dynamic_color.py   Color del tema «Dinámico» a partir de la portada
media_controls.py  Teclas multimedia y panel de medios de Windows
settings.py        Preferencias de la aplicación (tema, sonido, letras, secciones y velocidad)
profiles.py        Perfiles: dónde guarda cada uno sus ajustes, cambio sin reiniciar, gestión, importar/exportar y paso de los datos antiguos a «Normal»
episodes.py        Progreso de los episodios (perfil Podcast): posición y «escuchado»
seasons.py         Temporadas de los podcasts: por carpeta (por defecto), por nombre o asignadas a mano
tempo.py           Cambio de velocidad sin cambiar el tono (WSOLA), en el hilo de audio
bench.py           Mide el rendimiento (arranque, buscador, álbumes, medidor) con tu biblioteca
test_library.py    Pruebas de biblioteca, cola, playlists, favoritas, estadísticas y cachés
test_audio.py      Pruebas de audio (ReplayGain, True Peak, ecualizador paramétrico, crossfeed, limitador, crossfade, medidor de volumen)
Nomada.iss         Script del instalador (Inno Setup)
qml/               Interfaz de usuario
qml/images/        Icono, símbolo y pantalla de carga (recortados de iconos/iconos.jpg)
qml/AppLogo.qml    Símbolo de Nómada; en temas claros, con su cuadro oscuro
qml/ProfileLocationDialog.qml  Primera vez que se usa un perfil: con qué carpetas
qml/ProfileLocationPicker.qml  Elegir las carpetas de un perfil (las actuales u otra)
qml/ProfileManager.qml  Diálogos para crear, duplicar, renombrar, exportar, importar, restaurar y eliminar perfiles
qml/SeasonDialog.qml   «Mover a temporada…» (perfil Podcast)
iconos/            Hoja de iconos original y nomada.ico (instalador y accesos directos)
```

## Datos guardados

Las preferencias y la lista se guardan con `QSettings`. En Windows quedan en el registro, en
`HKEY_CURRENT_USER\Software\Nomada\Nomada`, no en la carpeta del programa. Lo comparten la
versión instalada, la portable y la del código fuente.

Cada perfil guarda lo suyo en el grupo `profiles\<id>`: biblioteca (carpetas, lista, cola y
canción en curso), tema, ecualizador, balance, ajustes de reproducción (y la velocidad, en los de
tipo Podcast), visualizador, letra y las secciones que muestra.
Las playlists (`playlists.json`) y las estadísticas (`estadisticas.sqlite`) también son de cada
perfil: cada playlist y cada escucha llevan el id de su perfil, y las de antes de los perfiles son
de «Normal». Al borrar un perfil se borran también las suyas.
El volumen, el dispositivo de salida, las favoritas y la opción de estadísticas son comunes. La primera vez
que se abre una versión con perfiles, los ajustes que ya había se copian al perfil «Normal»
(los originales se quedan donde estaban, por si se vuelve a una versión anterior).
Los perfiles propios usan ids `p-xxxxxxxx`; `profiles\order` guarda el orden y
`profiles\default` el perfil al abrir (vacío = el último usado). Un perfil exportado es un JSON
con `format: "nomada-perfil"`, su nombre, su tipo y sus ajustes; al importarlo se descarta
cualquier clave o valor desconocido.

El resto va en `%APPDATA%\Nomada\Nomada`:

| Archivo | Qué guarda |
| --- | --- |
| `playlists.json` | Las playlists |
| `portadas-playlists\` | Las imágenes elegidas para las playlists |
| `etiquetas.json` | Caché de etiquetas y del volumen analizado, de las canciones de todos los perfiles (se puede borrar: se vuelve a crear) |
| `estadisticas.sqlite` | Las estadísticas de escucha |
| `episodios.json` | Por dónde va cada episodio y cuáles ya se escucharon (perfiles de tipo Podcast) |
| `temporadas.json` | Temporadas asignadas a mano con «Mover a temporada…» |
