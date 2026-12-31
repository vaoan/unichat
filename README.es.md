# Unichat

[English](README.md) · Español

Bandeja de mensajes unificada para escritorio — **WhatsApp, Telegram, Signal, Instagram, Messenger,
Discord, Slack, Google Messages, X y LinkedIn en una sola app** — hecha en **Java 25 + JavaFX** para
Windows y macOS (Linux, compilándola). Inspirada en Beeper (misma idea y flujo de trabajo); el código es propio.
La app habla inglés y español, según tu sistema (Ajustes → Apariencia para elegir).

![Unichat en modo oscuro](docs/screenshots/oscuro.png)

| Claro | Paleta de comandos | Conectar una red |
|---|---|---|
| ![](docs/screenshots/claro.png) | ![](docs/screenshots/comandos.png) | ![](docs/screenshots/conectar-red.png) |

## Instalar

Descarga la última versión en **[Releases](https://github.com/vaoan/unichat/releases/latest)**. No necesita Java:
viene dentro.

| Sistema | Archivo | Servidor local incluido |
|---|---|---|
| Windows 10/11 (x64) | `Unichat-<versión>.msi` (instalador) o `Unichat-<versión>-windows.zip` (portable: descomprime y abre `Unichat\Unichat.exe`) | Sí (Signal todavía no) |
| macOS 13.3+ (Ventura) con Apple Silicon (M1 o posterior) | `Unichat-<versión>.dmg` | Sí |
| Mac Intel, Linux | Compílalo (ver [Compilar](#compilar)) | No: solo con un servidor propio ([docs/BRIDGES.md](docs/BRIDGES.md)) |

**La primera vez que la abres** aparece un aviso, porque la app todavía no está firmada con un certificado pagado:

- **macOS** («no se puede abrir porque Apple no puede comprobar…»): abre Ajustes del Sistema → Privacidad y
  seguridad, baja hasta el aviso de Unichat y pulsa **Abrir igualmente**. Solo se pide una vez.
- **Windows** («Windows protegió su PC»): pulsa **Más información** → **Ejecutar de todas formas**.

Para comprobar que el archivo es el publicado, compáralo con `sha256sums.txt` del mismo release
(`shasum -a 256 <archivo>` en Mac, `Get-FileHash <archivo>` en Windows).

Unichat avisa cuando hay una versión nueva (Ajustes → Privacidad para apagarlo; Ajustes → Acerca de para buscar
ahora).

## Riesgos de usar puentes

Unichat se conecta a cada red con los puentes de [mautrix](https://github.com/mautrix), que hacen lo mismo que la
app oficial o la web de esa red, pero **ninguna red los autoriza**. WhatsApp, Instagram, Facebook, LinkedIn o X
pueden pedirte que vuelvas a iniciar sesión, limitar tu cuenta o, en casos raros, suspenderla. Lo mismo pasa con
Beeper y con cualquier app no oficial. Si una cuenta es importante para tu trabajo, piénsalo antes de conectarla.

Qué sale de tu computador y a dónde: [docs/PRIVACIDAD.md](docs/PRIVACIDAD.md).

## Cómo funciona

Unichat es un cliente **Matrix**. Cada red llega mediante un *bridge* [mautrix](https://github.com/mautrix)
(igual que hacía Beeper). En Windows y en Mac con Apple Silicon, Unichat trae su propio servidor Matrix y lo
instala, arranca y vigila sin que hagas nada: descarga cada puente la primera vez que conectas esa red
([docs/NATIVE-SERVER.md](docs/NATIVE-SERVER.md)). También puede usar un servidor tuyo: en `server/` está todo
para montarlo con Docker en un comando ([docs/BRIDGES.md](docs/BRIDGES.md)).

¿Solo quieres verla? En la pantalla de inicio pulsa **Probar el modo demo**: datos de ejemplo en
memoria, con mensajes entrantes, "escribiendo…" y confirmaciones de lectura simulados.

Unichat corre como dos programas: el núcleo, que recibe, avisa, cuenta los no leídos y mantiene el ícono de la
bandeja, y la ventana. Cerrar la ventana termina solo la ventana; abrir Unichat otra vez (la bandeja, un aviso, la app)
la trae de vuelta donde la dejaste, con tus borradores.

El núcleo también puede usarse desde tu navegador:
`--core --web-front` abre la ventana web, que inicia sesión, lista tus chats, los abre y envía texto con el mismo
núcleo. Va camino de hacer todo lo que hace la ventana de escritorio (lo que le falta, y cuándo llega:
[docs/WEB-PARITY.md](docs/WEB-PARITY.md)). Cualquier otra ventana puede hablar con el núcleo de la misma forma
([docs/PROTOCOL.md](docs/PROTOCOL.md)).

## Funciones

- **Bandeja unificada** con insignia de red en cada avatar, fijados arriba, favoritos en cuadrícula.
- Filtros: Todos · No leídos · Favoritos · Prioridad baja · Archivados · por red (la barra lateral muestra
  solo las redes que tienes conectadas).
- **Hilos** con burbujas agrupadas, separadores de día, respuestas, reacciones, edición, borrado,
  emojis grandes, enlaces, **negrita**/*cursiva*/`código`, imágenes, archivos, video y audio.
- **Cargar chats anteriores**: una opción del menú de una red (clic derecho en su icono de la barra lateral) y de la barra de comandos (⌘K) pide al puente de cada red los chats que aún no trajo,
  de una red en una, tras un aviso que dice qué hace y qué riesgos tiene (Instagram solo si lo marcas).
  Nada se carga solo, y lo que llega viene leído.
- **Estado de las cuentas, claro y en vivo**: si una red deja de funcionar, una franja arriba de la lista lo dice.
  Roja con "Volver a vincular" si se cerró la sesión; ámbar mientras Unichat la recupera solo. En la barra lateral
  la red queda marcada. Con el servidor local, Unichat reinicia por su cuenta un puente que no responde, que lleva
  10 minutos desconectado o que se desconecta una y otra vez.
- **Telegram con tus propias claves**: Telegram exige que cada persona saque un `api_id` y `api_hash` gratis en
  my.telegram.org. Unichat los pide, con los pasos, al conectar Telegram; se cambian en Ajustes → Redes.
- **Servidores** (Discord, foros de Telegram): el encabezado de un canal muestra su servidor; un clic abre la lista
  de canales. Al abrir una notificación de un canal, la lista muestra su servidor con el canal marcado.
- **Favoritos**: clic derecho (o la tecla de menú) sobre un emoji, sticker o GIF, en el chat o en el panel lateral,
  para agregarlo o quitarlo de favoritos o de recientes. La pestaña **Favoritos** del panel los junta todos.
- **Stickers entre redes**: los sets de stickers de Telegram en el panel lateral (los tuyos y cualquiera que abras desde
  el menú de un sticker). Un sticker llega a cualquier red en un formato que acepte: un GIF animado llega a Telegram como
  sticker animado (un WebP animado, como los de WhatsApp, llega quieto).
- **Buscar stickers**, como en Telegram: una palabra («gato», «risa») encuentra los stickers del emoji que nombra, un
  emoji los suyos y el nombre de un set ese set, entre tus favoritos, recientes y todos tus sets. Si lo que escribes en
  el mensaje es un solo emoji, arriba del cuadro aparecen tus stickers de ese emoji y uno se envía en su lugar
  (Ajustes → Apariencia → Escritura lo apaga).
- **Escribir con IA**: en Ajustes → Escribir con IA puedes activar dos botones que usan Claude Code o Codex, si tienes
  alguno instalado. Uno escribe un borrador siguiendo tus instrucciones y con el chat como contexto; al pulsarlo, ese chat
  va al servicio de ese programa. El otro corrige la ortografía, las tildes y la redacción de lo que escribiste, cambiando
  lo mínimo; solo envía ese texto. El resultado queda en el cuadro de texto para que lo revises: nunca se envía solo.
  Con «Aprender cómo escribo», los borradores siguen tu estilo y aprenden de lo que les cambias; Ajustes muestra lo
  aprendido y te deja deshacerlo. También se puede corregir un mensaje tuyo ya enviado («Corregir con IA» en su menú):
  se corrige en segundo plano y se edita solo, con el cuadro de texto libre y el mensaje mostrándolo mientras tanto.
  «Corregir lo que envío» lo hace con cada uno que envías desde Unichat en este computador: después de enviar (sale
  al instante, como lo escribiste; muchas redes lo marcan después como editado) o antes de enviar (espera en una cola
  sobre el cuadro de texto mientras se corrige, que puedes cancelar o saltar, y sigues escribiendo; si otros
  escribieron mientras esperaba, sale como respuesta a lo último que se dijo). Con «Textos» guardados, se ven todas
  las versiones: lo que escribiste y su corrección.
- **Capturar una conversación**: «Capturar conversación…» en el menú de un mensaje elige un tramo entre dos marcadores (todo, sin dejar nada fuera) y hace una imagen de él tal como lo dibuja Unichat (encabezado, nombres, fotos, reacciones), en una imagen larga o varias del alto de la pantalla de un teléfono, para enviar a un chat, copiar o guardar.
- **Notas de voz a texto**: "Transcribir" bajo cada audio (o la tecla T). Usa Whisper, que viene con Unichat y
  corre en tu computador, gratis y sin enviar el audio a ningún servicio; el modelo (60 o 190 MB) se descarga
  la primera vez. En Ajustes → Voz a texto puedes elegir modelo e idioma, o poner tu propio comando
  (`{file}`, `{language}`). Claude Code y Codex no sirven para esto: no reciben audio.
- **Medios bajo demanda**: fotos, videos y archivos se descargan solo cuando los abres; lo descargado ocupa como
  máximo lo que elijas en Ajustes → Privacidad (1 GB por defecto).
- Estados de entrega (enviando → enviado → entregado → leído) e indicador de "escribiendo…".
- **Un scroll que no se mueve solo**: el chat sigue los mensajes nuevos solo mientras estás al final («● Al día» abajo a
  la derecha). Si subes, nada lo mueve, ni escribir ni enviar; el botón ↓ dice cuántos llegaron mientras tanto.
- Los mensajes de **WhatsApp Business** muestran sus botones (pagar un pedido, abrir un enlace) como chips. Se pulsan en
  WhatsApp en tu teléfono: el puente no puede pasar una pulsación.
- Compositor: Enter envía (configurable), adjuntar o arrastrar archivos, selector de emojis,
  ↑ edita tu último mensaje, borradores por chat. El clip ofrece archivo, **fotos o videos** (se envían como foto aunque sean
  WebP o de 24 MP: Unichat las pasa a JPEG de 2560 px, como hacen las apps oficiales; si no, Telegram las manda como
  archivo), documento (el original, sin comprimir), **muchos archivos** o **muchas fotos** (como foto): van uno por uno, en orden, con una barra arriba (como la del audio) que dice
  cuál va, a qué chat, cuánto falta y muestra la foto; se puede cancelar lo que falta.
  **Formato** (*negrita*, _cursiva_, ~tachado~, `código`, citas) como lo muestra cada red, también desde el menú del
  clic derecho en el cuadro o con ⌘B ⌘U ⌘⇧X; pega una imagen copiada o archivos para enviarlos.
- **Fotos protegidas contra la IA** (clip → «Foto protegida contra IA…»): el método de Mist, en tu computador, cambia la
  foto casi sin que se note para que una IA que la use para entrenar o editarla vea un patrón en su lugar. Tres niveles
  (unos 3, 8 o 25 minutos); se envía como PNG de su propio tamaño, hasta 4096 px. La primera vez descarga lo que
  necesita (~330 MB en Mac, ~500 MB en Windows). Macs con chip de Apple y Windows de 64 bits. Ninguna protección de
  este tipo es segura: una recompresión fuerte puede deshacer parte.
- **Guardar lo que envíen**: en las opciones de un chat (el engranaje de su perfil), fotos, videos, audios, documentos,
  GIFs y los videos de los enlaces se guardan en cuanto llegan, aunque el chat esté cerrado, en una carpeta por chat;
  también se puede guardar su pasado. «Guardar enlace» en el menú de un mensaje guarda uno cuando quieras. Los enlaces
  pasan por yt-dlp (y gallery-dl si lo tienes). «Textos» está encendido en cada chat hasta que lo desmarques allí: se
  guarda una copia de lo que se dice (lo tuyo y lo de los demás), para leer después un mensaje que se borró («Ver lo
  que decía…» en su menú, o el `.txt` del chat en su carpeta, que se hace cuando el chat guarda más que sus textos o
  eliges Textos allí tú mismo); cada computador tuyo suma lo que vio.
- **Tu propia nube**: Ajustes → Nube guarda tus ajustes, las opciones de los chats, lo que aprendió la IA y los archivos
  guardados en tu pCloud, Dropbox o WebDAV (Icedrive, Nextcloud…), iguales en cada computador.
- **La bóveda** (opcional, Ajustes → Nube → Bóveda): tus ajustes, las claves de Unichat (las de Telegram, las de los
  servicios de GIF, las de las apps de la nube), lo que aprendió la IA, los textos guardados, los mensajes fijados y las
  transcripciones de las notas de voz suben a tu almacenamiento cifrados con AES-256-GCM antes de salir del computador;
  cualquier computador conectado a la misma cuenta de almacenamiento la abre solo, sin código ni contraseña que guardar
  (así que quien entre a esa cuenta también puede abrirla: protégela con la verificación en dos pasos). Puedes seguir
  sin ella (y poner las claves a mano, como antes) y apagarla cuando quieras. No depende de subir multimedia, que tiene
  su propio interruptor.
- Acciones por chat: marcar leído/no leído, favorito, fijar, silenciar, prioridad baja, archivar,
  **recordatorios** (1 h, 3 h, mañana, el lunes), salir.
- Panel de información: participantes, multimedia compartida, descripción.
- **Ajustes → Cuentas** (también con el botón + de la barra): todas tus cuentas, una por fila; **Agregar cuenta** → eliges la red
  → un asistente con instrucciones, el código QR grande o el campo para pegar cookies/códigos. Puedes conectar
  varias cuentas de cada red (p. ej. WhatsApp personal y de trabajo), con alias, etiqueta en cada chat, filtro
  por cuenta y desconexión individual.
- **⌘K / Ctrl+K**: saltar a cualquier chat o ejecutar comandos.
- Notificaciones de escritorio y contador en la bandeja del sistema / barra de menús; el núcleo se queda en segundo plano al cerrar la ventana.
- Ajustes: tema claro/oscuro/sistema, color de acento, tamaño de letra, lista compacta,
  notificaciones, privacidad (confirmaciones de lectura, "escribiendo"), atajos.

## Accesibilidad

En **Ajustes → Accesibilidad**:

- **Tamaño de texto** de 85 % a 160 % (también con Ctrl/⌘ + / − / 0).
- **Alto contraste** (sigue el modo de alto contraste de Windows o «Aumentar contraste» de macOS, o se fuerza):
  colores sólidos, bordes marcados, burbujas delimitadas y color de acento oscurecido hasta cumplir WCAG AA (4.5:1).
- **Reducir movimiento** (sigue «Mostrar animaciones» de Windows / «Reducir movimiento» de macOS).
- **Fuente más legible** (Verdana), **más interlineado**, **indicador de foco reforzado**.
- **Acciones de mensaje siempre visibles** (sin depender del ratón).
- **Leer mensajes nuevos en voz alta** con la voz del sistema.

Lectores de pantalla (Narrador, VoiceOver, Orca): chats, mensajes, botones de solo ícono, imágenes,
reacciones e interruptores tienen descripción hablada.

Todo se puede usar **solo con teclado**: F6 / Shift+F6 salta entre barra lateral, lista, mensajes y campo de
texto; en los mensajes, ↑/↓ recorre, **R** responde, **E** edita, **Enter** abre las acciones (reaccionar está ahí),
**Esc** vuelve al campo de texto. El foco se ve al navegar con Tab.

## Compilar

Requisito: **JDK 25+** (Maven no hace falta, se usa el wrapper).

```bash
./run-dev.sh            # macOS / Linux: ejecutar desde el código
./mvnw test             # tests
./package.sh            # macOS: release/Unichat.app + .dmg · Linux: app-image (+ .deb)
```

Cada push a `main` compila los paquetes en GitHub Actions (artefactos `unichat-windows` y `unichat-macos` del run).
Para publicar una versión: cambia `<version>` en `pom.xml`, haz commit y empuja el tag `v<versión>`
(`git tag v1.1.0 && git push origin v1.1.0`); el workflow `build` crea el release con los paquetes y
`sha256sums.txt`. Un tag con sufijo (`v1.1.0-beta.1`) sale como pre-release y la app no lo ofrece como actualización.
El servidor, los puentes de Windows y los de X, Discord y WhatsApp para todos los sistemas los compila aparte el workflow
`natives` (ver [docs/NATIVE-SERVER.md](docs/NATIVE-SERVER.md#own-builds)).

```powershell
.\mvnw.cmd javafx:run   # Windows: ejecutar desde el código
.\package.ps1           # Windows: release\Unichat\Unichat.exe + zip (+ .msi con WiX 3)
```

Prueba de teclado y lector de pantalla con la UI real (necesita pantalla):

```bash
./mvnw test -Dtest=KeyboardUiTest -Dunichat.uiTests=true
```

Prueba de integración contra un servidor real (usuarios `alice` y `bob`, contraseña `pass1234`):

```bash
UNICHAT_IT_HOMESERVER=http://localhost:8008 ./mvnw test -Dtest=MatrixLiveIT
```

## Atajos

| Atajo | Acción |
|---|---|
| ⌘K / Ctrl+K | Buscar chats y comandos |
| F6 / Shift+F6 | Siguiente / anterior zona (barra, lista, mensajes, texto) |
| ⌘+ ⌘− ⌘0 / Ctrl+ Ctrl− Ctrl+0 | Tamaño de texto |
| Alt+↑ / Alt+↓ | Chat anterior / siguiente (con Shift: solo no leídos) |
| ⌘E / Ctrl+E | Archivar / desarchivar |
| ⌘⇧U / Ctrl+Shift+U | Marcar leído / no leído |
| ⌘1…4 / Ctrl+1…4 | Todos · No leídos · Favoritos · Prioridad baja |
| ⌘⇧I / Ctrl+Shift+I | Panel de información |
| ⌘I / Ctrl+I | Borrador con IA |
| ⌘O / Ctrl+O | Corregir ortografía y redacción con IA |
| ⌘, / Ctrl+, | Ajustes |

## Datos locales

Ajustes y sesión en `%APPDATA%\Unichat` (Windows), `~/Library/Application Support/Unichat` (macOS) o
`~/.config/unichat` (Linux). El token de acceso se guarda en texto plano en `session.properties`, que no se copia entre equipos. Para
llevarte tus datos a otro equipo enciende la bóveda en Ajustes → Nube → Bóveda y en el nuevo elige «Recuperar desde la nube»: tus ajustes, claves, textos guardados y las sesiones de Discord, X (te pide su PIN de Chat), Instagram, Messenger, LinkedIn y Slack van con ella, selladas; WhatsApp, Telegram, Signal y Google Messages los inicias de nuevo allí. Sin la nube, copia `settings.properties`, `preferences.json` (archivados, silenciados, favoritos y
carpetas), `media-library.json` con `media-library/` (tus stickers y GIFs favoritos) y `writing-style.md` (lo que la IA
aprendió de cómo escribes); con la nube esto pasa solo. Ahí mismo:
`cache/media` (fotos y videos vistos, con límite), `models/` (modelo de voz), `transcripts/` (transcripciones),
`tools/` (ffmpeg, yt-dlp, lo que necesita proteger fotos) y `logs/`.
Si vuelves a una versión anterior de Unichat te pedirá iniciar sesión otra vez, porque la sesión pasó a
`session.properties`; no se pierde nada.

## Limitaciones conocidas

- Sin cifrado de extremo a extremo de Matrix: configura los bridges sin cifrado (el `setup` ya lo hace).
- Lo que un puente no puede pasar se queda en el teléfono, como los botones de WhatsApp Business: Unichat los muestra y
  se pulsan en la app de la red.

## Code signing policy

Free code signing provided by [SignPath.io](https://about.signpath.io), certificate by [SignPath Foundation](https://signpath.org).

La solicitud a SignPath Foundation está en curso: hasta que se apruebe, los instaladores de Windows salen sin firmar
(ver [Instalar](#instalar)). Cuando se apruebe, solo se firma lo que compila GitHub Actions desde este repositorio
(`.github/workflows/build.yml`), y cada release se firma con la aprobación a mano de quien la aprueba.

- Autores y revisores (committers and reviewers): [vaoan](https://github.com/vaoan)
- Aprobadores (approvers): [vaoan](https://github.com/vaoan)

Privacidad: Unichat no envía nada a quien lo hizo. Lo que sale de tu computador, a dónde y cómo apagarlo está en
[docs/PRIVACIDAD.md](docs/PRIVACIDAD.md), y el instalador de Windows lo muestra antes de instalar.

## Licencia

El código de Unichat es [0BSD](LICENSE): úsalo, cópialo, modifícalo y distribúyelo como quieras, sin necesidad de
dar crédito. Eso cubre solo este código. Las piezas de terceros conservan sus propias licencias: JavaFX
(GPLv2 con excepción de classpath), las bibliotecas Java (Apache 2.0 y BSD), whisper.cpp (MIT), libwebp (BSD), tuwunel
y libolm (Apache 2.0). Los puentes de mautrix (AGPL-3.0) no vienen en la app: se descargan aparte al conectar cada red,
de sus releases oficiales o, en Windows, del release `natives-*` de este repositorio, compilados sin cambios desde
el código de cada versión (enlazado en ese release). X, Discord y WhatsApp vienen de ese release `natives-*` en todos
los sistemas: Discord con los arreglos de [`native/patches/discord/`](native/patches/discord/), WhatsApp con el comando
de [`native/patches/whatsapp/`](native/patches/whatsapp/), X en un commit que aún no tiene release; todos enlazados en
ese release.
La lista completa, con los textos de licencia, está en [THIRD-PARTY.md](THIRD-PARTY.md), que también va dentro de los paquetes.

---

No afiliado a Beeper ni a Automattic. Las marcas de cada red pertenecen a sus dueños.
