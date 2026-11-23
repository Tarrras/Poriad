package app.poruch.data.geo

expect suspend fun timeZoneAt(latitude: Double, longitude: Double): String?
