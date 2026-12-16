package com.cityofstars.uniapp.shared

data class SubAppEntry(val id: String, val displayName: String, val entryRoute: String)

class SubAppRegistry(entries: List<SubAppEntry>, homeRoute: String) {
    val entries = entries.toList()

    init {
        val ids = mutableSetOf<String>()
        val routes = mutableSetOf(homeRoute)
        for (entry in this.entries) {
            require(entry.id.isNotBlank() && entry.displayName.isNotBlank())
            require(entry.entryRoute.isNotBlank())
            require(ids.add(entry.id)) { "Duplicate sub-app ID: ${entry.id}" }
            require(routes.add(entry.entryRoute)) { "Route already in use: ${entry.entryRoute}" }
        }
    }
}
