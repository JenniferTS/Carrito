package com.example.carritonativo

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * Carrito diferencial de 3 ruedas: dos ruedas motrices (izquierda y derecha)
 * y una rueda loca de apoyo. Gira variando la velocidad de cada lado.
 */
class DriveState {
    val held = mutableMapOf<Int, String>()
    var steering = 0f
    var power = 153
    var joystick = true

    // Calibracion (se guarda en el telefono).
    var minPwm = 90          // PWM con el que la rueda empieza a moverse de verdad
    var trim = 0             // -30..30 %: >0 frena la rueda derecha, <0 la izquierda
    var spinPct = 60         // % de potencia al girar sobre su eje
    var invertLeft = false
    var invertRight = false
    var swapSides = false

    /** Prueba de un motor: (izquierda, derecha) en -1..1. Tiene prioridad sobre los controles. */
    @Volatile var test: Pair<Float, Float>? = null

    fun clear() { held.clear(); steering = 0f }
    fun release(id: Int) {
        if (held.remove(id) == "stick") steering = 0f
    }
    fun steer(raw: Float) {
        val x = raw.coerceIn(-1f, 1f)
        steering = if (abs(x) < .18f) 0f else sign(x) * ((abs(x)-.18f)/.82f)
    }

    /** Mezcla diferencial en -1..1 por lado, antes de calibrar. */
    fun mix(): Pair<Float, Float> {
        val throttle = if (held.containsValue("backward")) -1 else if (held.containsValue("forward")) 1 else 0
        val turn = if (joystick) steering else
            (if (held.containsValue("right")) 1f else 0f) - (if (held.containsValue("left")) 1f else 0f)
        if (throttle == 0) {
            // Sin acelerar: gira sobre su eje (una rueda adelante y la otra atras).
            val s = turn * spinPct / 100f
            return Pair(s, -s)
        }
        // Avanzando/retrocediendo: la rueda interior de la curva va mas lenta.
        return Pair(throttle * (if (turn < 0) 1 + turn else 1f),
                    throttle * (if (turn > 0) 1 - turn else 1f))
    }

    fun motors(): Pair<Int, Int> {
        var (l, r) = test ?: mix()
        if (trim > 0) r *= 1 - trim / 100f else if (trim < 0) l *= 1 + trim / 100f
        if (invertLeft) l = -l
        if (invertRight) r = -r
        val left = pwm(l); val right = pwm(r)
        return if (swapSides) Pair(right, left) else Pair(left, right)
    }

    /** 0 queda en 0; cualquier otro valor arranca en minPwm para que la rueda no se quede zumbando. */
    fun pwm(v: Float): Int {
        val a = abs(v).coerceAtMost(1f)
        if (a < .04f) return 0
        val top = power.coerceIn(0, 255)
        val floor = minPwm.coerceIn(0, top)
        return (sign(v) * (floor + a * (top - floor))).roundToInt()
    }
}
