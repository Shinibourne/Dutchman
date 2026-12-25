package com.shinibourne.dutchman.ui.navigation

/**
 * Whether a screen's back button may pop. The button must belong to the destination still on top (a screen that
 * is already leaving can be tapped again), and something must be left underneath: popping the start destination
 * leaves the NavHost empty, which shows as a blank screen.
 */
fun canPop(ownerEntryId: String, currentEntryId: String?, hasPrevious: Boolean): Boolean =
    hasPrevious && ownerEntryId == currentEntryId
