package com.example.quickband.navigation

/**
 * Single source of truth for all Navigation Compose route strings.
 *
 * Screens with arguments follow the `route/{arg}` pattern so NavHost
 * can extract them via [androidx.navigation.NavType].
 */
object AppDestinations {
    const val LANDING = "landing"
    const val CIVILIAN_ACCESS = "civilian_access"
    const val LINK_WATCH = "link_watch"
    const val TRY_AGAIN = "try_again"
    /** Receives `deviceId` (String) and `batteryPercent` (Int) as path args. */
    const val WATCH_LINKED = "watch_linked/{deviceId}/{batteryPercent}"
    /** Receives `mode` (String): `"civilian_signup"` or `"responder"`. */
    const val LOGIN = "login/{mode}"
    /** Civilian without a watch: optional name and number, then anonymous sign-in. */
    const val REPORTER_DETAILS = "reporter_details"
    const val CIVILIAN_HOME = "civilian_home"
    const val REPORTING = "reporting"
    const val SUBMITTED = "submitted"
    const val CIVILIAN_STATUS = "civilian_status"
    const val REPORT_HISTORY = "report_history"
    const val CIVILIAN_PROFILE = "civilian_profile"
    const val RESPONDER_PROFILE = "responder_profile"
    const val RESPONDER_HISTORY = "responder_history"
    const val RESPONDER_HOME = "responder_home"
    const val ASSIGNED_INCIDENTS = "assigned_incidents"
    const val PROXIMITY = "responder_proximity"
    const val INCIDENT_RESPONSE = "incident_response"
    const val STATUS_SUBMITTED = "responder_status_submitted"

    // ── Route builders (avoid string interpolation at call-sites) ─────────────

    fun watchLinked(deviceId: String, batteryPercent: Int) =
        "watch_linked/$deviceId/$batteryPercent"

    fun login(mode: String) = "login/$mode"
}
