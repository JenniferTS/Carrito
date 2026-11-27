package com.example.carritonativo

import org.junit.Assert.*
import org.junit.Test

class DriveStateTest {
    @Test fun twoFingersAndRelease() {
        val s=DriveState()
        s.held[4]="forward"; s.held[9]="stick"; s.steer(.6f)
        val (l,r)=s.motors()
        assertEquals(153,l); assertTrue(r in s.minPwm..152)
        s.release(9)
        assertEquals(Pair(153,153),s.motors())
        s.release(4); assertEquals(Pair(0,0),s.motors())
    }
    @Test fun stopClearsAllHeldControls() {
        val s=DriveState()
        s.held[2]="forward"; s.steer(1f); s.clear()
        assertEquals(Pair(0,0),s.motors())
        s.release(2); assertEquals(Pair(0,0),s.motors())
    }
    @Test fun reverseAndArrowMixing() {
        val s=DriveState(); s.joystick=false
        s.held[1]="backward"; s.held[2]="left"
        // Reversa girando: la rueda interior (izquierda) se detiene.
        assertEquals(Pair(0,-153),s.motors())
        // Solo flecha: gira sobre su eje al 60 % -> 90+0.6*(153-90)=127.8
        s.release(1); assertEquals(Pair(-128,128),s.motors())
    }
    @Test fun boundsAndDeadZone() {
        val s=DriveState(); s.power=999; s.steer(5f)
        assertEquals(Pair(189,-189),s.motors())          // 90+0.6*165
        s.spinPct=100; assertEquals(Pair(255,-255),s.motors())
        s.steer(.1f); assertEquals(Pair(0,0),s.motors())
    }
    @Test fun minPwmLiftsSlowInnerWheel() {
        val s=DriveState(); s.power=255; s.minPwm=100
        s.held[1]="forward"; s.steer(.9f)                 // curva cerrada a la derecha
        val (l,r)=s.motors()
        assertEquals(255,l)
        assertTrue("la rueda interior no debe quedar por debajo del minimo: $r", r==0 || r>=100)
    }
    @Test fun invertAndSwapMapWheelsToChannels() {
        val s=DriveState(); s.power=200; s.minPwm=0
        s.test=Pair(1f,0f)                                // solo rueda izquierda adelante
        assertEquals(Pair(200,0),s.motors())
        s.invertLeft=true; assertEquals(Pair(-200,0),s.motors())
        s.swapSides=true; assertEquals(Pair(0,-200),s.motors())  // ahora sale por OUT3/OUT4
        s.test=null; assertEquals(Pair(0,0),s.motors())
    }
    @Test fun trimSlowsOneSide() {
        val s=DriveState(); s.power=200; s.minPwm=0; s.held[1]="forward"
        s.trim=10; assertEquals(Pair(200,180),s.motors())
        s.trim=-10; assertEquals(Pair(180,200),s.motors())
    }
}
