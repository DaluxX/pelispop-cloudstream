# PelisPop para Cloudstream

Repositorio no oficial de extensiones para [Cloudstream](https://github.com/recloudstream/cloudstream) con el catálogo de [PelisPop](https://pelispop.mov): **series, anime y doramas** en español. No incluye películas.

## Instalación en Cloudstream

1. Abre Cloudstream.
2. Ve a **Ajustes → Extensiones → Añadir repositorio**.
3. Pega esta URL (es el manifiesto del repositorio, no `plugins.json`):

   ```text
   https://raw.githubusercontent.com/DaluxX/pelispop-cloudstream/builds/repo.json
   ```

4. Guarda, abre el repositorio **PelisPop** e instala la extensión.
5. En la pantalla principal de Cloudstream, elige el proveedor **PelisPop**.

> Se recomienda usar una versión reciente de Cloudstream (estable o pre-release).

## Contenido y funciones

- **Inicio** con filas de: Últimos episodios, Series, Series populares, Anime, Anime populares y Doramas.
- **Buscador** con resultados paginados de series y anime.
- **Fichas completas**: sinopsis, año, géneros, reparto, póster, recomendaciones y lista de temporadas y episodios.
- **Reproducción** con enlaces separados por servidor e idioma (Latino, Castellano, Subtítulos) cuando están disponibles.
- **Servidores** según el episodio: VidHigh, FileSunny, DoodStream y otros compatibles con los extractores de Cloudstream.
- **Temporadas**: se cargan todos los episodios disponibles de cada serie o anime.

## Notas

- La disponibilidad de servidores e idiomas depende de cada episodio y puede cambiar con el tiempo.
- Algunos servidores (por ejemplo, Voe) pueden pedir verificación humana y no devolver enlace; si ocurre, prueba con otro servidor.
- Si un episodio no carga, prueba otro servidor o inténtalo de nuevo más tarde.
- El funcionamiento depende de la web de origen; si esta cambia, el repositorio puede necesitar una actualización.

## Actualizaciones

La rama `builds` se regenera automáticamente mediante GitHub Actions cada vez que se publica un cambio en `main`. Cloudstream detecta las nuevas versiones por el número de versión de la extensión.

## Aviso legal

Proyecto no oficial y sin relación con PelisPop ni con Cloudstream. La extensión no aloja ni distribuye contenido: únicamente enlaza al sitio de origen y a sus reproductores externos. Uso personal y educativo; respeta la legislación de tu país.

## Créditos

- [Cloudstream](https://github.com/recloudstream/cloudstream) y su comunidad de extensiones.
- [recloudstream/extensions](https://github.com/recloudstream/extensions) y [recloudstream/TestPlugins](https://github.com/recloudstream/TestPlugins) por la base de la plantilla.
- [NiceHttp](https://github.com/Blatzar/NiceHttp), [Jsoup](https://jsoup.org/) y [Jackson](https://github.com/FasterXML/jackson).
