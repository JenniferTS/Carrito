package com.example.carritonativo

import org.junit.Assert.*
import org.junit.Test

class DriveStateTest {
    @Test fun twoFingersAndRelease() {
        val s=DriveState()
        s.held[4]="forward"; s.held[9]="stick"; s.steer(.6f)
        val (l,r)=s.motors()
        assertEquals(153,l); assertTrue(r in 1..152)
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
        assertEquals(Pair(0,-153),s.motors())
        s.release(1); assertEquals(Pair(-153,153),s.motors())
    }
    @Test fun boundsAndDeadZone() {
        val s=DriveState(); s.power=999; s.steer(5f)
        assertEquals(Pair(255,-255),s.motors())
        s.steer(.1f); assertEquals(Pair(0,0),s.motors())
    }
}
