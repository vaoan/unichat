# Privacidad

[English](PRIVACY.md) · Español

Unichat no tiene servidores propios ni cuentas propias. No recoge estadísticas de uso ni informes de errores, y
no se envía nada por su cuenta a quien lo hizo.

## Dónde están tus mensajes

- **Con el servidor local** (la opción por defecto en Mac y Windows), el servidor Matrix (tuwunel) y los puentes
  corren en tu computador y solo escuchan en `127.0.0.1`. Tus mensajes van de tu computador a cada red (WhatsApp,
  Telegram…) directamente, como en la app oficial de cada una.
- **Con un servidor propio** (Docker, `server/`), pasan por el servidor que tú montaste.
- Las fotos, videos y archivos se quedan en la red de origen y se descargan cuando los abres. Lo descargado se
  guarda en `cache/media`, con el límite que elijas en Ajustes → Privacidad.
- La sesión (`session.properties`) y las claves del servidor local se guardan en texto plano en tu carpeta de
  usuario. Cualquiera con acceso a tu cuenta del computador puede leerlas, igual que los mensajes.

## Qué sale de tu computador

| Qué | A dónde | Cuándo |
|---|---|---|
| Tus mensajes y lo que envías | La red de cada chat | Siempre: es la app |
| La descarga de los puentes y del servidor | GitHub (mautrix y el repositorio de Unichat) | Al conectar una red por primera vez, o al actualizar |
| Buscar actualizaciones (las de Unichat y las versiones de los puentes que usa este equipo) | La API de GitHub (`api.github.com`), sin datos tuyos | Una vez al día, si está activado (Ajustes → Privacidad) |
| ffmpeg y el modelo de Whisper o de RNNoise | GitHub y Hugging Face | La primera vez que se necesitan (ffmpeg se apaga en Ajustes → Redes → Instalar el conversor automáticamente) |
| Lo que necesita proteger una foto contra la IA: uv y Python, PyTorch, el codificador de imágenes de Stable Diffusion y el patrón de Mist | GitHub, PyPI (`pypi.org`, `files.pythonhosted.org`) y Hugging Face | Solo la primera vez que eliges «Foto protegida contra IA…» en el clip, después de avisarte. La foto se protege en tu equipo y solo va al chat |
| Lo que lleva un enlace (un video, fotos), en un chat con «Guardar lo que envíen en este chat» encendido (el engranaje de su perfil), o cuando eliges «Guardar enlace» en el menú de un mensaje: yt-dlp, y gallery-dl si lo tienes | GitHub (yt-dlp, la primera vez) y luego el sitio del enlace (YouTube, Instagram, TikTok…). Si pones las cookies de un sitio en un archivo llamado `*cookie*.txt` en tu carpeta de Descargas, van a ese sitio, como cuando inicias sesión en él. Si no, una publicación, reel o video del propio Instagram o Facebook (instagram.com, facebook.com, fb.watch) se guarda, y un reel se reproduce en Unichat, con la sesión con la que Unichat tiene iniciada su conexión de Instagram o Facebook en este equipo: solo las cookies de ese sitio, enviadas solo a ese sitio, en un archivo que solo tú puedes leer y que se borra al terminar la descarga (o en la siguiente, si Unichat se cerró mientras tanto), así que una publicación que pide iniciar sesión (o que no se muestra a todo el mundo) también se guarda | Solo para esos chats y esos enlaces; lo guardado queda en tu equipo (y en tu almacenamiento, si conectaste uno) |
| **Tu propio almacenamiento** (Ajustes → Nube, apagado hasta que conectes uno) | La cuenta de pCloud, Dropbox o WebDAV que conectes (Icedrive, Nextcloud…). El inicio de sesión ocurre en tu navegador, en la página del servicio; Dropbox solo ve la carpeta propia de Unichat | Más o menos una vez por minuto y después de guardar algo: tus ajustes y las opciones de cada chat (nunca lo propio de este computador: la sesión e inicios de sesión de WhatsApp, Telegram, Signal y Google Messages, sus carpetas, los comandos que ejecuta, el programa de IA que usa y cuánto disco ocupan sus cachés; tus claves —las de Telegram, las de los servicios de GIF, las de las apps de la nube— solo con la bóveda encendida, cifradas), qué chats marcaste como no leídos, tu biblioteca de medios (stickers, GIF y emoji favoritos y recientes, cuántas veces reaccionaste con cada uno) y el archivo propio de cada sticker y GIF favorito (`Unichat/Library`, para que otro computador lo muestre y lo envíe), lo que la IA aprendió de cómo escribes (`writing-style.md`, y las versiones que reemplazó), los archivos que guarda «Guardar lo que envíen en este chat» y los textos de los chats que los guardan (todos los chats lo hacen por defecto, tus mensajes y los de los demás, pero nunca el chat del bot de un puente, por donde pasan los inicios de sesión; desmarcar «Textos» entre sus tipos en las opciones de un chat lo detiene allí, y esa elección viaja), con quién escribió cada uno, el chat y cuándo: la copia de cada computador, en `Unichat/Texts`, para que los demás puedan leer lo que se borró (donde se guardan tus propios textos, también lo que escribiste antes de que la IA lo corrigiera, aunque nunca salió al chat); suben en cuanto se guardan, y los de los demás bajan cuando miras un mensaje borrado. En tu computador quedan en tu carpeta de datos, legibles solo por tu cuenta. Tu acceso a ella queda en este computador. Unichat no borra allí nada tuyo salvo las copias sin cifrar que pasa a la bóveda, las carpetas con sus nombres viejos (`Multimedia`, `Ajustes`, `Textos`, `Bóveda`), movidas una vez, en el propio servicio, a los ingleses (`Media`, `Settings`, `Texts`, `Vault`), cada una borrada entera cuando cada archivo en ella está confirmado con su nuevo nombre (una carpeta con algo que no lo está se queda, intacta), (cada una cuando su copia cifrada se lee entera, nunca mientras no hayas confirmado que guardaste el código de recuperación) y la bóveda misma cuando la apagas o la borras. Con la bóveda encendida (Ajustes → Nube → Bóveda), todo lo anterior menos los archivos guardados sube cifrado (AES-256-GCM) con una llave que el servicio nunca ve, y otro computador solo lo abre con tu código de recuperación o tu contraseña; también solo allí, sellado, lo que escribiste: el borrador de cada chat y las correcciones de la IA, de las que aprendió y de las que aún no (lo que propuso, lo que enviaste, el mensaje que respondía, el chat y cuándo), y dónde vas en cada chat: hasta dónde lo leíste (su mensaje más nuevo de otra persona, nombrado solo por cuándo se envió, nada de lo que decía; otro computador marca el chat leído hasta él con un recibo privado, que nunca llega a la red, solo cuando ese mismo mensaje es el más nuevo allí, nunca más allá: uno que llegue a tu servidor justo cuando sale el recibo deja el chat marcado como no leído) y dónde lo dejaste leyendo (del mismo modo), qué servidores de Discord encendiste o apagaste (el id de cada servidor, con el id de tu cuenta de Discord, para que otro computador con esa misma cuenta haga lo mismo en su propio puente), los chats que borraste o dejaste (el id de cada chat en su red y cuándo, para que otro computador deje también su copia, salvo que un mensaje más nuevo haya traído el chat de vuelta), el aviso de actualización que descartaste, y los valores de inicio de sesión (cookies, tokens) de Discord, X, Instagram, Messenger, LinkedIn y Slack, para que otro computador entre en ellas por sí solo (el PIN de Chat de X viaja con ellos cuando lo escribes en un computador y X lo acepta, y también la contraseña de verificación en dos pasos de Telegram cuando Telegram la acepta: otro computador al que se deja entrar en Telegram la envía por sí solo solo cuando Telegram la pide, y una que Telegram rechaza no se vuelve a enviar desde ese computador; se guarda solo en los computadores que tienen la bóveda, en el archivo de ajustes propio de este computador, legible solo por tu cuenta, y se borra de él cuando la bóveda se apaga, se borra o se olvida allí), y un archivito por computador con su nombre, en qué redes tiene la sesión iniciada, dónde está Google Messages y cuándo se vio por última vez; los demás computadores encuentran los textos guardados y los muestran sobre ese chat marcados como del otro computador. WhatsApp, Telegram, Signal y Google Messages nunca viajan (solo un código de inicio de sesión de Telegram, unos 30 segundos, para que un computador tuyo deje entrar a otro: abajo); al apagarla tus ajustes, lo que aprendió la IA, los textos y (cada computador los suyos) los archivos de los favoritos vuelven a subir sin cifrar y la bóveda se borra de la cuenta (tus llaves, los mensajes fijados, los borradores, las correcciones de la IA, hasta dónde leíste cada chat y dónde lo dejaste, y las transcripciones de las notas de voz, que solo lleva la bóveda, quedan entonces en cada computador; los valores de inicio de sesión y la contraseña en dos pasos de Telegram se borran, nunca se devuelven sin cifrar) |
| Búsqueda de GIFs | El buscador de GIFs elegido (Ajustes → GIFs) | Cuando buscas |
| Los enlaces de los mensajes | La página del enlace, sin cookies; para un post de X, la API pública de FxTwitter (api.fxtwitter.com) | Al mostrar un mensaje con enlace, para mostrar su vista previa (título, texto, imagen, video) y saber si tiene video. Nunca a tu red local. Se apaga en Ajustes → Privacidad → Conexiones → Vistas previas de los enlaces |
| **Escribir con IA** (apagado por defecto) | El servicio de Claude Code o Codex, con tu cuenta | Solo al pulsar el botón: el chat abierto para un borrador; solo tu texto (y `writing-style.md`) para corregirlo, o un mensaje tuyo ya enviado con «Corregir con IA» en su menú. Con «Corregir lo que envío» encendido, cada mensaje que envías desde Unichat en este computador: justo después de que sale («después de enviar») o antes de que salga («antes de enviar»). Un mensaje ya enviado lo reemplaza su corrección como una edición, sin preguntarte (salvo si la corrección añade un enlace, una mención, un comando o mucho más texto: entonces no se toca); el original queda en el historial de ediciones de la red. Antes de enviar, lo que sale es la corrección, también sin preguntarte: como lo escribiste si la corrección falla o añade algo, y los comandos (`!…`, `/…`) siempre como los escribiste. Con «Aprender cómo escribo», también tus mensajes de ese chat y lo que cambiaste de los borradores, con el mensaje al que respondía cada uno, para actualizar `writing-style.md` (tu forma de escribir, guardada en tu carpeta de datos; las versiones que reemplazó quedan en `writing-style-history/`, y van a tu almacenamiento con él si conectaste uno). Un borrador también lleva algunas de tus correcciones anteriores (lo que propuso, lo que enviaste, el mensaje que respondía), primero las de ese chat; se guardan en `writing-style-learned.json` en este computador y, con la bóveda encendida, en tu almacenamiento, cifradas, para que tus otros computadores también aprendan de ellas. Las que aún no aprendió (`writing-style-corrections.json`) también van allí: el primero de tus computadores que aprende de ellas las gasta en todos.  Si lo que escribiste tiene datos entre [corchetes], puede buscarlos en internet: solo búsquedas, nunca abrir páginas |

Las confirmaciones de lectura se eligen en Ajustes → Privacidad: al abrir el chat, **al responder** (abrir un chat no
avisa a nadie; al escribir o reaccionar en él, la otra persona ve que leíste todo hasta ahí) o nunca. La app de la red en tu teléfono marca como
leído por su cuenta si abres el chat allí.

Las notas de voz se transcriben en tu computador con Whisper: el audio no sale de él.

## La bóveda

Opcional (Ajustes → Nube → Bóveda), solo con tu propio almacenamiento conectado. No se envía nada a nadie más que a
ese almacenamiento: ni a un servidor de Unichat ni a otro tercero.

- **Lo que sube, sellado**: tus ajustes y las opciones de los chats, lo que aprendió la IA, los textos de los chats que
  los guardan, tus claves (las de Telegram, las de los servicios de GIF, las de las apps de la nube, el PIN de Chat de X cuando X lo aceptó, la contraseña en dos pasos de Telegram cuando Telegram la aceptó), los mensajes fijados,
  las transcripciones de las notas de voz y los valores de inicio de sesión (cookies, tokens) de las redes que entran
  con ellos (X, Instagram, Facebook Messenger, Discord, LinkedIn, Slack; nunca Google Messages), para que otro computador
  tuyo entre en ellas por sí solo; una cuenta que quitas en un computador se quita en todos. La sesión de Telegram nunca viaja: un
  computador tuyo sin Telegram le pide a uno que lo tiene que lo deje entrar, escribiendo en la bóveda el código QR de
  inicio de sesión de su propio puente (vale unos 30 segundos, se renueva mientras espera, durante 5 minutos como mucho),
  y el computador con Telegram lo acepta con su propia sesión, como lo haría un teléfono al escanear ese QR; cada
  computador queda como un dispositivo de Telegram propio, y el que lo dejó entrar te dice a cuál, y desde dónde se conecta
  según Telegram. El computador nuevo comprueba que entró en tu cuenta, y si no cierra la sesión enseguida. Un computador
  deja entrar como mucho tres dispositivos al día, y nunca uno cuyo archivo dice que ya tiene Telegram. Una cuenta con
  contraseña de dos pasos la pide en el computador nuevo: entonces (y solo entonces) se envía la guardada sellada en la
  bóveda, o la escribes allí, en ese mismo paso, y se guarda sellada para tus otros computadores. El dispositivo se
  llama «Unichat» y el nombre del computador. Cerrar el dispositivo de un
  computador desde la lista de Telegram lo deja fuera hasta que inicies sesión allí a mano. Cada archivo se cifra en tu computador con AES-256-GCM antes de salir. La
  multimedia guardada no forma parte de ella.
- **Lo que queda en cada computador**: la llave de la bóveda, tu acceso al almacenamiento, la sesión y los inicios de
  sesión de las redes (salvo los valores de arriba, con la bóveda encendida; WhatsApp, Telegram, Signal y Google Messages nunca salen), y lo propio de ese computador (rutas, comandos, y sus dos interruptores en Ajustes → Nube: si sube lo que guardan los chats y si toma los ajustes de la cuenta, que la cuenta nunca enciende). La llave de la bóveda se guarda en tu carpeta de
  datos, legible solo por tu cuenta, como el resto de lo que hay allí.
- **Quién puede leer qué**: basta con estar conectado a tu cuenta de almacenamiento para abrir la bóveda: cualquier
  computador tuyo conectado a ella la abre solo, sin código ni contraseña que guardar. Para eso, una entrada que abre la
  llave de la bóveda se guarda en el propio almacenamiento, con su propia llave al lado. Así que tu servicio de
  almacenamiento, y quien entre a tu cuenta allí, también puede abrir la bóveda, y también escribir en ella: cambiar lo
  que guarda (los valores de inicio de sesión de las redes, tus claves) para que tus computadores lo tomen, o poner allí
  una bóveda a la que se unen tus computadores que no tienen una, enviándole sus valores de inicio de sesión, o pedirle a
  tu computador con Telegram que deje entrar un dispositivo suyo (te avisa de cada uno que deja entrar, no más de tres al
  día, y Telegram lo muestra en Ajustes → Dispositivos, donde puedes cerrarlo). Protege esa
  cuenta (una contraseña fuerte y la verificación en dos pasos). Lo que el cifrado sigue haciendo es que cada archivo no se pueda leer por sí
  solo (una copia o un enlace compartido de un archivo, sin la carpeta de la bóveda). Un código de recuperación o una
  contraseña son extras opcionales. Un computador que tiene la llave puede leer todo lo de la bóveda; «Cambiar la llave»
  en la página deja fuera a un computador que quites, siempre que ya no esté conectado a tu cuenta de almacenamiento
  (cierra allí su sesión, o quita el acceso de Unichat en los ajustes del servicio): uno que siga conectado puede volver
  a abrirla. Un
  computador toma una llave nueva solo cuando la llave que tiene la avala, así que quien solo tenga tu almacenamiento no
  puede darle una; pero un computador quitado sigue teniendo la llave anterior, y uno tuyo que estaba apagado mientras lo
  quitabas puede ser engañado por él hasta que abras allí la bóveda con el código de recuperación o una contraseña puesta después de quitarlo (una contraseña
  anterior, devuelta por el computador quitado, puede abrir su llave): puede darle una llave
  suya, o hacerle creer que la bóveda se apagó, para que suba sin cifrar.
- **Si otro cambia el almacenamiento**: si el archivo de la bóveda se borra, o su llave cambia, sin que lo haga Unichat,
  tus computadores dejan de enviar nada personal y lo dicen en Ajustes → Nube → Bóveda; no vuelven a subir sin cifrar
  por su cuenta. Solo una bóveda apagada de verdad (deja una marca que solo su llave pudo escribir) lo hace, en los
  computadores que la tenían abierta; uno que siguió sin ella, nunca la abrió o estaba apagado cuando su llave cambió por
  última vez te pregunta una vez incluso entonces.
- **Apagarla** (Ajustes → Nube → Bóveda): tus ajustes, lo que aprendió la IA y los textos vuelven al almacenamiento sin
  cifrar, queda en `Unichat/Settings` una marca de que se apagó y la bóveda se borra de la cuenta. Tus claves, los mensajes fijados y las transcripciones, que solo lleva la
  bóveda, quedan en cada computador y no se suben sin cifrar; los valores de inicio de sesión de las redes se borran de
  la cuenta y de la copia de la bóveda de cada computador (cada uno sigue con la sesión iniciada como está).
- También puedes seguir sin ella en un computador («Seguir sin la bóveda en este equipo»): entonces nada personal sube
  ni baja desde él, y pones tus claves a mano.

## Registros

Los errores se guardan en `logs/unichat.log` dentro de la carpeta de datos. Antes de escribir cada línea se
quitan tokens, contraseñas, números de teléfono, correos, identificadores de usuarios y salas, y el texto de los
mensajes (`support/Redactor`). «Copiar informe de
errores» (Ajustes → Acerca de) copia la versión, el sistema y las últimas líneas del registro al portapapeles. Nada se
envía solo: tú decides si lo pegas en un reporte.

## Tus cuentas

Las redes no autorizan los puentes. Ver «Riesgos» en el [README](../README.es.md#riesgos-de-usar-puentes).
