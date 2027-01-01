# Repositorio de Cloudstream para PelisPop

Extensión no oficial para [Cloudstream 3/4](https://github.com/recloudstream/cloudstream) que usa
[pelispop.mov](https://pelispop.mov) para ver **series, anime y doramas** (los doramas están
catalogados como series en la web). No incluye películas.

El repositorio incluye todo lo necesario para compilarse solo con GitHub Actions y publicar
el plugin (`PelisPop.cs3`) y el catálogo (`plugins.json`) en la rama `builds`.

## Características

- **Inicio** con pestañas: Últimos episodios, Series, Series populares, Anime, Anime populares y Doramas.
- **Búsqueda** con paginación (`/search?s=...&page=N`), filtrada a series y anime.
- **Ficha** de serie/anime: sinopsis, año, géneros, reparto, póster, recomendaciones y todas las temporadas/episodios.
- **Reproducción**:
  - `VidHigh` y `FileSunny`: extracción propia (API de *tracking* cifrada del reproductor).
  - `DoodStream`: extracción propia mediante `/pass_md5`.
  - `Voe`, `Filemoon`, `StreamWish`, `VidHide`, etc.: se delegan en los extractores integrados de Cloudstream.
  - Se muestran todos los servidores e idiomas disponibles (`Latino`, `Castellano`, `Subtítulos`…), etiquetados en el nombre del enlace.
- **Pruebas**: tests unitarios de parseo y criptografía + test de integración opcional contra la web real.

> La lista de servidores cambia entre episodios y entre peticiones (a veces aparecen 4 servidores y
> a veces 3). `Voe` actualmente exige una verificación humana (ALTCHA), por lo que puede no devolver
> enlaces; el resto de servidores sí funcionan.

## Publicar el repositorio en GitHub (recomendado)

No hace falta instalar Java ni Android SDK: GitHub Actions compila el plugin y crea la rama
`builds` automáticamente.

1. Crea un repositorio **público** en GitHub (por ejemplo `pelispop-cloudstream`), vacío
   (sin README, sin `.gitignore` y sin licencia).
2. Sube a la rama principal (`main` o `master`) **todo el contenido de esta carpeta**, incluyendo
   la carpeta oculta `.github`, `gradlew`, `gradle/` y la carpeta `PelisPop/`.
   - Opción sencilla: en GitHub, **Add file → Upload files**, arrastra todo el contenido del
     proyecto y haz commit.
   - También puedes usar Git:
     ```bash
     git init
     git add .
     git commit -m "PelisPop para Cloudstream"
     git branch -M main
     git remote add origin https://github.com/TU_USUARIO/TU_REPO.git
     git push -u origin main
     ```
3. En GitHub entra en **Settings → Actions → General → Workflow permissions**, marca
   **Read and write permissions** y guarda. (Es necesario para que el workflow publique la rama
   `builds`.)
4. Si es la primera vez, ve a la pestaña **Actions**, habilita los workflows si GitHub lo pide y
   ejecuta el workflow **Build** (o haz cualquier push a `main`/`master`).
5. Cuando el workflow termine en verde, existirá la rama `builds` con:
   - `PelisPop.cs3`
   - `plugins.json`

   La URL del repositorio para Cloudstream es:
   ```
   https://raw.githubusercontent.com/TU_USUARIO/TU_REPO/builds/plugins.json
   ```
6. En Cloudstream: **Ajustes → Extensiones → Añadir repositorio** (el icono `+` o "Add repository"),
   pega la URL anterior, guarda y entra en el repositorio **PelisPop** para instalar la extensión.
   Usa una versión reciente de Cloudstream (estable o pre-release).

### Actualizar la extensión

Cada vez que cambies el código, sube el número de versión en
`PelisPop/build.gradle.kts` (`version = 1` → `2`, `3`…) y haz push. El workflow reconstruirá
`builds` y Cloudstream detectará la actualización.

> `GITHUB_REPOSITORY` lo define GitHub Actions automáticamente (`usuario/repo`), por lo que las
> URLs de `plugins.json` se generan solas. El valor `TU_USUARIO/pelispop-cloudstream` del
> `build.gradle.kts` es solo el valor por defecto para compilaciones locales.

## Compilar en local (opcional)

Requisitos:

- JDK 17 (`JAVA_HOME`).
- Android SDK con `platforms;android-35`, `build-tools;35.0.0` y `platform-tools`
  (`ANDROID_HOME` / `ANDROID_SDK_ROOT`).

```bash
# Linux / macOS
./gradlew PelisPop:testDebugUnitTest
./gradlew make makePluginsJson

# Windows
gradlew.bat PelisPop:testDebugUnitTest
gradlew.bat make makePluginsJson
```

Salidas:

- `PelisPop/build/PelisPop.cs3`
- `build/plugins.json`

Para que `plugins.json` tenga tu URL real en una compilación local, define antes
`GITHUB_REPOSITORY=TU_USUARIO/TU_REPO` (en PowerShell: `$env:GITHUB_REPOSITORY="TU_USUARIO/TU_REPO"`).
Si no, se usa el valor de ejemplo.

### Pruebas

- `./gradlew PelisPop:testDebugUnitTest` ejecuta los tests unitarios (sin red).
- Test de integración opcional contra pelispop.mov y los servidores reales:
  - Linux/macOS: `PELISPOP_LIVE_TEST=1 ./gradlew PelisPop:testDebugUnitTest --tests "com.pelispop.LiveTest"`
  - PowerShell: `$env:PELISPOP_LIVE_TEST="1"; .\gradlew.bat PelisPop:testDebugUnitTest --tests "com.pelispop.LiveTest"`

  Este test comprueba inicio, búsqueda, carga de una serie y extracción de enlaces.

## Estructura del proyecto

```
.github/workflows/build.yml      Workflow: tests, build y publicación en la rama builds
build.gradle.kts                 Configuración Gradle/Cloudstream
settings.gradle.kts              Incluye automáticamente las carpetas de plugins
gradle/, gradlew, gradlew.bat    Gradle Wrapper 8.12
PelisPop/
  build.gradle.kts               Metadatos del plugin (versión, autor, tipos, icono…)
  src/main/kotlin/com/pelispop/
    PelisPopPlugin.kt            Punto de entrada (@CloudstreamPlugin)
    PelisPopProvider.kt          MainAPI: inicio, búsqueda, ficha y loadLinks
    PelisPopParsers.kt           Parseo de HTML/JSON de la web (funciones puras)
    PelisPopExtractors.kt        Extracción de VidHigh/FileSunny/DoodStream y fallback integrado
    Crypto.kt                    AES/Base64/hex y protocolos de cifrado del reproductor
  src/test/kotlin/...            Tests unitarios y test de integración opcional
  src/test/resources/fixtures/   HTML/JSON de ejemplo capturados de la web
```

## Notas técnicas

- **Enlaces del reproductor de PelisPop**: cada página `/vidurl/<id>/` incluye un `dataLink`
  cifrado con AES-256-CBC; la clave es `SHA-256(LINK_CHALLENGE + LINK_SALT)` y ambos valores
  cambian en cada render. El IV son los primeros 16 bytes del Base64 decodificado.
- **VidHigh / FileSunny**: el reproductor pide `/api/stream/tracking?c=<slug cifrado>` y devuelve
  el JSON cifrado en la cabecera `X-Tracking`. La clave/IV se derivan de ciertos caracteres
  Unicode fijos y del hostname; está implementado en `TrackingCrypto`.
- Si la web cambia su HTML, sus endpoints o el cifrado, habrá que actualizar
  `PelisPopParsers.kt` / `Crypto.kt` / `PelisPopExtractors.kt` y volver a publicar.

## Descargo de responsabilidad

Proyecto con fines educativos y de uso personal. La extensión no aloja ni distribuye contenido:
solo lee el sitio `pelispop.mov` y los reproductores externos que este enlaza. No está afiliada a
PelisPop ni a Cloudstream. Revisa las leyes de tu país y los términos de los sitios que utilices;
los autores no se responsabilizan del uso que se haga de este código.

## Créditos

- Basado en la estructura de [recloudstream/extensions](https://github.com/recloudstream/extensions)
  y [recloudstream/TestPlugins](https://github.com/recloudstream/TestPlugins).
- [Cloudstream](https://github.com/recloudstream/cloudstream), [NiceHttp](https://github.com/Blatzar/NiceHttp),
  [Jsoup](https://jsoup.org/) y [Jackson](https://github.com/FasterXML/jackson).
