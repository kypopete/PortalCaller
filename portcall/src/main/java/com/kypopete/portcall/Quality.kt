package com.kypopete.portcall

/**
 * Picks a picture size the connection can carry well: a sharp small picture beats a blocky big one.
 * The same rules as server/public/quality.js.
 */
class Quality {
    class Step(val scale: Double, val fps: Int, val kbps: Int, val up: Int, val down: Int)

    var step = 0
        private set
    private var best = 0 // The largest picture this device can keep up with
    private var good = 0
    private var bad = 0

    val weak get() = step >= 2
    val now get() = STEPS[step]

    /** Give it a reading every 2 seconds. True if the step changed. */
    fun reading(kbps: Double, loss: Double, struggling: Boolean): Boolean {
        val poor = kbps < now.down || loss > 0.1 || struggling
        val roomy = step > best && kbps >= STEPS[step - 1].up && loss < 0.03
        bad = if (poor) bad + 1 else 0
        good = if (roomy && !poor) good + 1 else 0
        // Quick to protect the call, slow to risk it again.
        if (bad >= 2 && step < STEPS.lastIndex) {
            // Go straight to a size that fits, rather than one at a time.
            do step++ while (!struggling && kbps < now.down)
            if (struggling) best = step
        } else if (good >= 4) {
            step--
        } else {
            return false
        }
        good = 0
        bad = 0
        return true
    }

    companion object {
        val STEPS = listOf(
            Step(1.0, 30, 2200, 1200, 900), // 720p
            Step(4 / 3.0, 25, 1000, 600, 450), // 540p
            Step(2.0, 20, 450, 250, 180), // 360p
            Step(3.0, 15, 200, 0, 0), // 240p
        )
    }
}
