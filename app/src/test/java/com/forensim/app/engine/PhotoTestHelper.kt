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

/** Tests: overall photos of the scene as found, with the lens wide. */
internal fun SimulationGame.photographScene(times: Int = SCENE_SHOTS_WANTED) {
    repeat(times) {
        post(GameAction.PhotographScene); step(0.016f)
        input.photoZoom = PhotoFraming.MIN_ZOOM
        post(GameAction.TakePhoto(null)); step(0.016f)
    }
}

/** Tests: hand every sealed package over, recording each seal as it really is. */
internal fun SimulationGame.handOverAll(recipient: String = "Lab intake officer") {
    val seals = recordsSnapshot().filter { it.packageTool != null }.associate { it.placed.id to sealCheck(it.placed.id)!!.condition }
    post(GameAction.Handoff(recipient, seals)); step(0.016f)
}
