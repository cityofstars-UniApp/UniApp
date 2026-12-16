package com.cityofstars.uniapp

import com.cityofstars.uniapp.sample.Sample

internal val installedApps: List<SubApp> = listOf(
    SubApp(Sample.entry, Sample::install),
)
