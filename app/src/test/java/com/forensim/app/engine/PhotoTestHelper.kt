package com.forensim.app.engine

/**
 * Tests: if a camera or scale tap opened the viewfinder, take the photo the way a player would,
 * zooming in step by step until the shot counts.
 */
internal fun SimulationGame.snapIfViewfinder() {
    var zoom = PhotoFraming.MIN_ZOOM
    while (photoActive && zoom <= PhotoFraming.MAX_ZOOM) {
        input.photoZoom = zoom
        post(GameAction.TakePhoto(null)); step(0.016f)
        zoom += 0.5f
    }
}
