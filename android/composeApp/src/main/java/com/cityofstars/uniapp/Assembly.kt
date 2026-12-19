package com.cityofstars.uniapp

import android.content.Context
import com.cityofstars.uniapp.capture.Capture
import com.cityofstars.uniapp.sample.Sample

internal lateinit var installedApps: List<SubApp>
    private set

internal fun initializeAssembly(context: Context) {
    val capture = Capture(context)
    capture.bindServices()
    installedApps = listOf(
        SubApp(Sample.entry, Sample::install),
        SubApp(capture.entry, capture::install),
    )
}
