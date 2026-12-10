package com.tvcaster.app

import android.app.Application
import com.tvcaster.app.di.AppContainer

class TVCasterApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
