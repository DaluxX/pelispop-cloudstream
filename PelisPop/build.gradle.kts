// Increase this integer every time you publish an update so Cloudstream
// detects the new version of the plugin.
version = 2

cloudstream {
    description = "Series, anime y doramas en español latino desde PelisPop"
    authors = listOf("PelisPop Extension")

    /**
     * Status int as one of the following:
     * 0: Down
     * 1: Ok
     * 2: Slow
     * 3: Beta-only
     **/
    status = 1

    // TvTypes shown in Cloudstream's extension manager
    tvTypes = listOf("TvSeries", "Anime")

    language = "es"

    // Icon shown in the repository/extension list
    iconUrl = "https://pelispop.mov/themes/torofilm/img/faviconf.png"
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
}
