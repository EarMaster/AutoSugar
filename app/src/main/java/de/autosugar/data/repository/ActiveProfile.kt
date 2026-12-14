package de.autosugar.data.repository

import de.autosugar.data.model.NightscoutProfile

/**
 * The one rule for which profile is active, shared by the car, the widget, the monitor and the
 * phone settings: the profile with [id] if it is among [enabled], otherwise the first enabled
 * profile in the user's order, or `null` when none is enabled.
 */
fun pickActiveProfile(enabled: List<NightscoutProfile>, id: String?): NightscoutProfile? =
    enabled.find { it.id == id } ?: enabled.firstOrNull()
