package com.example.carritonativo

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

class DriveState {
    val held = mutableMapOf<Int, String>()
    var steering = 0f
    var power = 153
    var joystick = true
    fun clear() { held.clear(); steering = 0f }
    fun release(id: Int) {
        if (held.remove(id) == "stick") steering = 0f
    }
    fun steer(raw: Float) {
        val x = raw.coerceIn(-1f, 1f)
        steering = if (abs(x) < .18f) 0f else sign(x) * ((abs(x)-.18f)/.82f)
    }
    fun motors(): Pair<Int, Int> {
        val throttle = if (held.containsValue("backward")) -1 else if (held.containsValue("forward")) 1 else 0
        val turn = if (joystick) steering else
            (if (held.containsValue("right")) 1f else 0f) - (if (held.containsValue("left")) 1f else 0f)
        val p = power.coerceIn(0,255)
        return if (throttle == 0) Pair((p*turn).roundToInt(),(-p*turn).roundToInt())
        else Pair((throttle*p*(if(turn<0) 1+turn else 1f)).roundToInt(),
                  (throttle*p*(if(turn>0) 1-turn else 1f)).roundToInt())
    }
}
