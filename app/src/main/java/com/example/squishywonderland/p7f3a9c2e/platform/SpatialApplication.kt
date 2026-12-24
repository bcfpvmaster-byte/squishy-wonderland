package com.example.squishywonderland.p7f3a9c2e.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.example.squishywonderland.p7f3a9c2e.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
