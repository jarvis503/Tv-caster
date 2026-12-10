package com.tvcaster.app.ui.navigation

object Routes {
    const val ONBOARDING = "onboarding"
    const val BROWSER = "browser"
    const val LIBRARY = "library"
    const val LIBRARY_WITH_SECTION = "library/{section}"
    const val SETTINGS = "settings"
    const val ABOUT = "about"
    const val PLAYER = "player"
    const val DEBUG = "debug"

    fun libraryRoute(section: String = "library"): String = "library/$section"
}
