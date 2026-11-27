package com.example.carritonativo

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.min
import kotlin.math.sqrt

class DriveView(context: Context, val state: DriveState,
    private val changed: (Boolean) -> Unit) : View(context) {
    var connected=false
        set(value) { field=value; if(!value) state.clear(); invalidate() }
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val mint=Color.rgb(102,242,193)
    private val white=Color.rgb(230,238,249)
    private var scale=1f
    private var ox=0f
    private var oy=0f
    private val rects=mutableMapOf<String,RectF>()
    private val cx=710f
    private val cy=158f
    private val radius=106f
    private var knobX=0f
    private var knobY=0f
    init { contentDescription="Controles del carrito: pedales a la izquierda, direccion a la derecha"; isFocusable=true }
    fun clear() { state.clear(); knobX=0f; knobY=0f; invalidate() }
    private val cyan=Color.rgb(45,226,230)
    private val orange=Color.rgb(255,180,35)
    private val pink=Color.rgb(255,78,121)
    private fun text(c:Canvas,s:String,x:Float,y:Float,size:Float,color:Int=white) {
        paint.shader=null; paint.color=color; paint.style=Paint.Style.FILL; paint.textSize=size
        paint.typeface=Typeface.create("sans-serif-condensed",Typeface.BOLD); paint.textAlign=Paint.Align.CENTER
        c.drawText(s,x,y,paint)
    }
    private fun line(c:Canvas,x:Float,y:Float,x2:Float,y2:Float,color:Int,width:Float=1f) {
        paint.shader=null; paint.color=color; paint.style=Paint.Style.STROKE; paint.strokeWidth=width
        c.drawLine(x,y,x2,y2,paint)
    }
    private fun plate(c:Canvas,r:RectF,color:Int,active:Boolean) {
        val cut=13f
        val path=Path().apply {
            moveTo(r.left+cut,r.top); lineTo(r.right,r.top); lineTo(r.right,r.bottom-cut)
            lineTo(r.right-cut,r.bottom); lineTo(r.left,r.bottom); lineTo(r.left,r.top+cut); close()
        }
        paint.style=Paint.Style.FILL
        paint.shader=LinearGradient(r.left,r.top,r.right,r.bottom,
            if(active) intArrayOf(Color.argb(180,40,100,110),Color.argb(220,12,26,44))
            else intArrayOf(Color.argb(230,24,35,54),Color.argb(200,10,17,29)),null,Shader.TileMode.CLAMP)
        c.drawPath(path,paint); paint.shader=null
        paint.style=Paint.Style.STROKE; paint.color=if(active) color else Color.argb(130,80,108,136)
        paint.strokeWidth=if(active) 2.5f else 1f; c.drawPath(path,paint)
        line(c,r.left+17,r.top,r.left+52,r.top,color,3f)
        line(c,r.right-45,r.bottom,r.right-15,r.bottom,color,2f)
    }
    private fun button(c:Canvas,id:String,r:RectF,arrow:String,label:String) {
        rects[id]=r
        val active=state.held.containsValue(id)
        val color=if(id=="backward") pink else orange
        plate(c,r,color,active)
        val cx=r.centerX(); val cy=r.centerY()-14
        paint.style=Paint.Style.STROKE; paint.color=if(active) color else Color.argb(95,255,255,255)
        paint.strokeWidth=1.5f; c.drawCircle(cx,cy,33f,paint)
        text(c,arrow,cx,cy+15,44f,color)
        text(c,label,cx,r.bottom-30,12f,white)
        text(c,if(id=="backward") "REV" else if(id=="forward") "DRIVE" else "TURN",cx,r.bottom-15,8f,color)
        for(i in 0..3) line(c,r.left+12+i*7,r.top+18,r.left+15+i*7,r.top+12,color,1.5f)
    }
    override fun onDraw(canvas:Canvas) {
        super.onDraw(canvas)
        scale=min(width/900f,height/290f)
        ox=(width-900*scale)/2; oy=(height-290*scale)/2
        canvas.save(); canvas.translate(ox,oy); canvas.scale(scale,scale)
        paint.style=Paint.Style.FILL
        paint.shader=RadialGradient(450f,140f,480f,intArrayOf(Color.rgb(18,34,54),Color.rgb(7,12,22)),null,Shader.TileMode.CLAMP)
        canvas.drawRect(0f,0f,900f,290f,paint); paint.shader=null
        // Tactical grid and lane markings.
        for(i in 0..18) line(canvas,i*50f,0f,i*50f,290f,Color.argb(20,76,170,205))
        for(i in 0..6) line(canvas,0f,i*48f,900f,i*48f,Color.argb(20,76,170,205))
        line(canvas,360f,0f,410f,290f,Color.argb(35,45,226,230))
        line(canvas,540f,0f,490f,290f,Color.argb(35,45,226,230))
        text(canvas,"01  /  MOVIMIENTO",126f,20f,10f,orange)
        text(canvas,"02  /  DIRECCION",710f,20f,10f,cyan)
        rects.clear()
        if(state.joystick) {
            button(canvas,"backward",RectF(22f,112f,158f,278f),"↓","REVERSA")
            button(canvas,"forward",RectF(174f,48f,344f,278f),"↑","ACELERAR")
            paint.style=Paint.Style.FILL
            paint.shader=RadialGradient(cx,cy,radius,intArrayOf(Color.argb(105,18,114,137),Color.argb(40,17,40,67)),null,Shader.TileMode.CLAMP)
            canvas.drawCircle(cx,cy,radius,paint); paint.shader=null
            paint.style=Paint.Style.STROKE; paint.strokeWidth=1.5f; paint.color=Color.argb(100,45,226,230)
            canvas.drawCircle(cx,cy,radius,paint); canvas.drawCircle(cx,cy,radius*.72f,paint)
            paint.color=cyan; paint.strokeWidth=4f
            val ring=RectF(cx-radius,cy-radius,cx+radius,cy+radius)
            for(i in 0..3) canvas.drawArc(ring,i*90f+12,48f,false,paint)
            for(i in 0..31) {
                val a=i*Math.PI*2/32
                val outer=radius-8; val inner=radius-(if(i%4==0) 18 else 12)
                line(canvas,cx+kotlin.math.cos(a).toFloat()*inner,cy+kotlin.math.sin(a).toFloat()*inner,
                    cx+kotlin.math.cos(a).toFloat()*outer,cy+kotlin.math.sin(a).toFloat()*outer,
                    Color.argb(110,45,226,230))
            }
            line(canvas,cx-55,cy,cx+55,cy,Color.argb(80,45,226,230))
            line(canvas,cx,cy-55,cx,cy+55,Color.argb(80,45,226,230))
            val active=state.held.containsValue("stick")
            paint.style=Paint.Style.FILL
            paint.shader=LinearGradient(cx,cy-36,cx,cy+36,
                intArrayOf(if(active) cyan else Color.rgb(42,101,123),Color.rgb(12,42,65)),null,Shader.TileMode.CLAMP)
            canvas.drawCircle(cx+knobX,cy+knobY,36f,paint); paint.shader=null
            paint.style=Paint.Style.STROKE; paint.color=cyan; paint.strokeWidth=2
                .toFloat(); canvas.drawCircle(cx+knobX,cy+knobY,36f,paint)
            text(canvas,"✦",cx+knobX,cy+knobY+8,23f,white)
            text(canvas,"DESLIZA PARA GIRAR",cx,284f,9f,cyan)
        } else {
            button(canvas,"forward",RectF(22f,30f,314f,144f),"↑","AVANZAR")
            button(canvas,"backward",RectF(22f,160f,314f,278f),"↓","RETROCEDER")
            button(canvas,"left",RectF(565f,100f,710f,278f),"←","IZQUIERDA")
            button(canvas,"right",RectF(726f,100f,875f,278f),"→","DERECHA")
        }
        // Vehicle silhouette and actual configured power (not a speed sensor).
        text(canvas,if(connected) "ENLACE ACTIVO" else "EN ESPERA",450f,46f,11f,if(connected) cyan else orange)
        text(canvas,"RC / CONTROL",450f,64f,8f,Color.rgb(112,140,162))
        canvas.save(); canvas.translate(450f,139f)
        paint.style=Paint.Style.STROKE; paint.strokeWidth=1f; paint.color=Color.argb(65,45,226,230)
        canvas.drawCircle(0f,0f,52f,paint)
        // 3 ruedas: dos motrices atras (izquierda/derecha) y una rueda loca adelante.
        for(side in listOf(-1,1)) {
            paint.style=Paint.Style.FILL; paint.color=Color.rgb(53,78,99)
            canvas.drawRoundRect(RectF(side*23f-7,10f,side*23f+7,36f),3f,3f,paint)
        }
        paint.style=Paint.Style.STROKE; paint.strokeWidth=1.5f; paint.color=Color.rgb(83,108,129)
        canvas.drawCircle(0f,-49f,6f,paint)
        paint.style=Paint.Style.FILL; paint.color=Color.rgb(27,49,68)
        canvas.drawRoundRect(RectF(-18f,-43f,18f,43f),8f,8f,paint)
        paint.style=Paint.Style.STROKE; paint.strokeWidth=1.5f; paint.color=cyan
        canvas.drawRoundRect(RectF(-18f,-43f,18f,43f),8f,8f,paint)
        line(canvas,-11f,-16f,11f,-16f,cyan,3f)
        line(canvas,-11f,17f,11f,17f,orange,3f)
        line(canvas,0f,-36f,0f,35f,Color.argb(110,45,226,230))
        canvas.restore()
        text(canvas,"${state.power*100/255}%",450f,225f,28f,orange)
        text(canvas,"POTENCIA MAXIMA",450f,240f,8f,Color.rgb(155,176,196))
        for(i in 0..9) {
            paint.style=Paint.Style.FILL
            paint.color=if(i<state.power*10/255) orange else Color.rgb(39,53,69)
            canvas.drawRect(391f+i*12,251f,400f+i*12,256f,paint)
        }
        text(canvas,if(connected) "LISTO PARA CONDUCIR" else "CONECTA BLUETOOTH",450f,278f,8f,Color.rgb(120,150,174))
        canvas.restore()
    }
    private fun updateStick(x:Float,y:Float) {
        val dx=x-cx; val dy=y-cy; val d=sqrt(dx*dx+dy*dy)
        val divisor=if(d>radius-36) d/(radius-36) else 1f
        knobX=dx/divisor; knobY=dy/divisor
        state.steer(knobX/(radius-36))
    }
    override fun onTouchEvent(e:MotionEvent):Boolean {
        if(!connected) return true
        val index=e.actionIndex; val id=e.getPointerId(index)
        val x=(e.getX(index)-ox)/scale; val y=(e.getY(index)-oy)/scale
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN,MotionEvent.ACTION_POINTER_DOWN -> {
                val control=rects.entries.firstOrNull{it.value.contains(x,y)}?.key
                if(control!=null) state.held[id]=control
                else if(state.joystick && !state.held.containsValue("stick") &&
                    (x-cx)*(x-cx)+(y-cy)*(y-cy)<=radius*radius) {
                    state.held[id]="stick"; updateStick(x,y)
                }
                changed(false)
            }
            MotionEvent.ACTION_MOVE -> {
                val stick=state.held.entries.firstOrNull{it.value=="stick"}?.key
                if(stick!=null) {
                    val i=e.findPointerIndex(stick)
                    if(i>=0) updateStick((e.getX(i)-ox)/scale,(e.getY(i)-oy)/scale)
                }
                changed(false)
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_POINTER_UP -> {
                if(state.held.containsKey(id)) {
                    if(state.held[id]=="stick") { knobX=0f; knobY=0f }
                    state.release(id); changed(true)
                }
                if(e.actionMasked==MotionEvent.ACTION_UP) performClick()
            }
            MotionEvent.ACTION_CANCEL -> { clear(); changed(true) }
        }
        invalidate(); return true
    }
    override fun performClick():Boolean { super.performClick(); return true }
}
