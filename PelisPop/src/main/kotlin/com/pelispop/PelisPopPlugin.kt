package com.pelispop

import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin

@CloudstreamPlugin
class PelisPopPlugin : BasePlugin() {
    override fun load() {
        registerMainAPI(PelisPopProvider())
    }
}
