package de.autosugar.car

import de.autosugar.data.model.NightscoutProfile

/**
 * The profile the car screen should switch to after the shared active profile changed to [newId]
 * while it shows [shownId], or `null` to stay. The car's own switch writes the same id back, so a
 * value equal to [shownId] is that echo; a profile missing from [profiles] (disabled in between)
 * is left to the screen's own fallback; `null` means the active profile was cleared.
 */
fun externalSwitchTarget(newId: String?, shownId: String, profiles: List<NightscoutProfile>): String? =
    newId?.takeIf { it != shownId && profiles.any { profile -> profile.id == it } }
