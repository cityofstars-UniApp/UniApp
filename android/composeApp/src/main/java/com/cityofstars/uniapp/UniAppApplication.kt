package com.cityofstars.uniapp

import android.app.Application

class UniAppApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        initializeAssembly(this)
    }
}
