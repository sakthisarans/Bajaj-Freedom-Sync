package com.sakthisaran.freedon.interfaces

interface NavigationCallback {
    fun onDestinationReached()
    fun onGpsStateChange(isActive: Boolean)
    fun onNavigationProgress(maneuver: Int, distanceToTurn: Int, distanceLeft: Double, etaSeconds: Int, instruction: String)
    fun onNavigationStart()
    fun onNavigationStop()
}
