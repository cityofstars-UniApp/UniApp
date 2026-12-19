package com.cityofstars.uniapp

import android.app.Application

class UniAppApplication : Application() {
    internal lateinit var assembly: AppAssembly
        private set

    override fun onCreate() {
        super.onCreate()
        assembly = initializeAssembly(this)
    }
}
