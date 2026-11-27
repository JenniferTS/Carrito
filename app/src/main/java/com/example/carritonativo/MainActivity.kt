package com.example.carritonativo

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*

class MainActivity : Activity() {
    private val ui=Handler(Looper.getMainLooper())
    private val state=DriveState()
    private lateinit var controller:BluetoothController
    private lateinit var panel:DriveView
    private lateinit var status:TextView
    private lateinit var connect:Button
    private lateinit var mode:Button
    private var connecting=false
    private var foreground=false
    private val mint=Color.rgb(102,242,193)
    private val ticker=object:Runnable {
        override fun run() {
            if(foreground && controller.connected) {
                val (l,r)=state.motors(); controller.drive(l,r)
            }
            ui.postDelayed(this,120)
        }
    }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        loadCalibration()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        controller=BluetoothController { connected,message ->
            val wasConnecting=connecting
            connecting=false; panel.clear(); panel.connected=connected
            status.text=if(connected) "$message · $currentName" else message
            status.setTextColor(if(connected) mint else Color.rgb(175,190,208))
            connect.text=if(connected) "CONECTADO" else "BLUETOOTH"; connect.isEnabled=true
            // Fallo al conectar (apagado, lejos, otro firmware): ofrecer otro carrito en vez de quedar trabado.
            if(!connected && wasConnecting && foreground) {
                status.text="$currentName no respondio: $message"
                adapterQuiet()?.let { showPicker(it,"$currentName no respondio · elige otro") }
            }
        }
        val root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            background=GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.rgb(15,23,39),Color.rgb(5,10,19)))
            setPadding(dp(18),dp(8),dp(18),dp(10))
        }
        root.setOnApplyWindowInsetsListener { view,insets ->
            if(Build.VERSION.SDK_INT>=28) {
                val cut=insets.displayCutout
                view.setPadding(dp(18)+(cut?.safeInsetLeft ?: 0),dp(8)+(cut?.safeInsetTop ?: 0),
                    dp(18)+(cut?.safeInsetRight ?: 0),dp(10)+(cut?.safeInsetBottom ?: 0))
            }
            insets
        }
        val header=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
        val brand=TextView(this).apply { text="RUSH  //  RC"; textSize=23f; setTextColor(Color.rgb(255,180,35)); typeface=Typeface.create("sans-serif-condensed",Typeface.BOLD_ITALIC); gravity=Gravity.CENTER_VERTICAL; letterSpacing=0.06f }
        header.addView(brand,LinearLayout.LayoutParams(0,dp(48),1f))
        mode=button("JOYSTICK") {
            halt(); state.joystick=!state.joystick
            mode.text=if(state.joystick) "JOYSTICK" else "FLECHAS"; panel.invalidate()
        }
        header.addView(mode)
        connect=button("BLUETOOTH") {
            halt()
            when {
                connecting -> { dropConnection(); status.text="Conexion cancelada"; chooseDevice(forcePicker=true) }
                controller.connected -> connectedMenu()
                else -> chooseDevice()
            }
        }
        // Atajo: mantener pulsado abre directo el buscador.
        connect.setOnLongClickListener { halt(); dropConnection(); chooseDevice(forcePicker=true); true }
        header.addView(connect)
        header.addView(button("POTENCIA") { settings() })
        header.addView(button("DETENER") { halt() }.apply { setTextColor(Color.rgb(255,101,119)) })
        root.addView(header)
        status=TextView(this).apply {
            text="Pulsa BLUETOOTH para buscar el carrito · manten pulsado para elegir otro"
            textSize=12f; setTextColor(Color.rgb(175,190,208))
            setSingleLine(true); ellipsize=android.text.TextUtils.TruncateAt.END
            setOnClickListener {
                halt()
                AlertDialog.Builder(this@MainActivity).setTitle("Estado de conexion")
                    .setMessage(text).setPositiveButton("Listo",null).show()
            }
        }
        root.addView(status,LinearLayout.LayoutParams(-1,dp(27)))
        panel=DriveView(this,state) { released ->
            if(released) controller.stop()
            else { val (l,r)=state.motors(); controller.drive(l,r) }
        }
        root.addView(panel,LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root)
        ui.post(ticker)
    }
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun button(label:String,action:()->Unit)=Button(this).apply {
        text=label; textSize=10f; isAllCaps=false
        val accent=when(label) {
            "DETENER" -> Color.rgb(255,78,121)
            "BLUETOOTH" -> Color.rgb(45,226,230)
            else -> Color.rgb(255,180,35)
        }
        setTextColor(accent); typeface=Typeface.create("sans-serif-condensed",Typeface.BOLD)
        letterSpacing=.06f; minWidth=0; minimumWidth=0
        setPadding(dp(6),0,dp(6),0); stateListAnimator=null
        val shape=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.rgb(29,41,59),Color.rgb(13,22,36))).apply {
            cornerRadius=dp(8).toFloat()
            setStroke(dp(1),Color.argb(145,Color.red(accent),Color.green(accent),Color.blue(accent)))
        }
        background=RippleDrawable(ColorStateList.valueOf(Color.argb(80,Color.red(accent),Color.green(accent),Color.blue(accent))),shape,null)
        layoutParams=LinearLayout.LayoutParams(dp(if(label=="BLUETOOTH") 116 else 90),dp(39)).apply {
            marginStart=dp(8)
        }
        setOnClickListener { action() }
    }
    private fun halt() { state.test=null; if(::panel.isInitialized) panel.clear(); controller.stop() }
    private val prefs by lazy { getSharedPreferences("carrito",MODE_PRIVATE) }
    private var finder:CarritoFinder?=null
    private var picker:AlertDialog?=null
    private fun closePicker() { finder?.stop(); finder=null; picker?.dismiss(); picker=null }
    private var pickAfterPermission=false

    private fun neededPermissions():Array<String> =
        if(Build.VERSION.SDK_INT>=31) arrayOf(Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.BLUETOOTH_SCAN)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    private fun granted(p:String)=Build.VERSION.SDK_INT<23 || checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED

    /** Toque corto: reconecta al ultimo carrito sin preguntar. Si no hay, abre el buscador. */
    private fun chooseDevice(forcePicker:Boolean=false) {
        if(Build.VERSION.SDK_INT>=31 && !granted(Manifest.permission.BLUETOOTH_CONNECT)) {
            pickAfterPermission=forcePicker; requestPermissions(neededPermissions(),71); return
        }
        try {
            val bt=adapter() ?: return
            val last=prefs.getString("last",null)
            if(!forcePicker && last!=null && bt.bondedDevices.any { it.address==last }) {
                startConnect(bt,last,prefs.getString("lastName",null) ?: "carrito"); return
            }
            if(!neededPermissions().all(::granted)) {
                pickAfterPermission=true; requestPermissions(neededPermissions(),71); return
            }
            showPicker(bt)
        } catch(e:SecurityException) { status.text="Permite Dispositivos cercanos para conectar Bluetooth" }
        catch(e:Exception) { status.text=e.message ?: "No se pudo abrir Bluetooth" }
    }
    private fun adapter():android.bluetooth.BluetoothAdapter? {
        val bt=getSystemService(BluetoothManager::class.java)?.adapter
        if(bt==null) { status.text="Este telefono no tiene Bluetooth"; return null }
        if(!bt.isEnabled) {
            status.text="Activa Bluetooth y vuelve a pulsar BLUETOOTH"
            startActivity(Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE)); return null
        }
        return bt
    }
    private var currentName="carrito"
    private fun dropConnection() {
        controller.disconnect(); connecting=false; panel.connected=false; connect.text="BLUETOOTH"
    }
    private fun adapterQuiet()=try {
        getSystemService(BluetoothManager::class.java)?.adapter?.takeIf { it.isEnabled }
    } catch(_:Exception) { null }
    private fun connectedMenu() {
        AlertDialog.Builder(this).setTitle("Conectado a $currentName")
            .setItems(arrayOf("Cambiar de carrito","Desconectar")) { _,which ->
                dropConnection()
                if(which==0) chooseDevice(forcePicker=true) else status.text="Desconectado de $currentName"
            }
            .setNegativeButton("Seguir",null).show()
    }
    private fun startConnect(bt:android.bluetooth.BluetoothAdapter,address:String,name:String) {
        closePicker(); currentName=name
        connecting=true; connect.isEnabled=true; connect.text="CANCELAR"; panel.clear()
        status.text="Conectando a $name... (si pide vincular, acepta)"
        controller.connect(bt,address) {
            prefs.edit().putString("last",address).putString("lastName",name).apply()
        }
    }
    /** Lista solo carritos: vinculados primero y despues los que aparezcan al buscar. */
    @android.annotation.SuppressLint("MissingPermission")
    private fun showPicker(bt:android.bluetooth.BluetoothAdapter,title:String="Buscando carritos...") {
        closePicker()
        val last=prefs.getString("last",null)
        val found=mutableListOf<android.bluetooth.BluetoothDevice>()
        val labels=mutableListOf<String>()
        val list=ArrayAdapter(this,android.R.layout.simple_list_item_1,labels)
        fun add(d:android.bluetooth.BluetoothDevice,tag:String) {
            if(found.any { it.address==d.address }) return
            found.add(d); labels.add("${CarritoFinder.safeName(d) ?: "Carrito"}  ·  $tag\n${d.address}")
            list.notifyDataSetChanged()
        }
        bt.bondedDevices.filter { CarritoFinder.isCarrito(CarritoFinder.safeName(it)) }.sortedBy { if(it.address==last) 0 else 1 }.forEach { add(it,if(it.address==last) "★ ultimo" else "vinculado") }
        lateinit var dialog:AlertDialog
        val scan=CarritoFinder(this,bt,
            onFound={ d -> ui.post { add(d,"nuevo") } },
            onFinished={ ui.post {
                if(dialog.isShowing) dialog.setTitle(if(found.isEmpty()) "Ningun carrito cerca: enciende el ESP32" else "Carritos encontrados")
            } })
        finder=scan
        dialog=AlertDialog.Builder(this).setTitle(title)
            .setAdapter(list) { _,which ->
                val d=found[which]; startConnect(bt,d.address,CarritoFinder.safeName(d) ?: "carrito")
            }
            .setNegativeButton("Cancelar",null)
            .setNeutralButton("Ajustes Bluetooth") { _,_ -> startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            .setOnDismissListener { scan.stop(); if(finder===scan) finder=null; if(picker===dialog) picker=null }
            .create()
        picker=dialog
        dialog.show()
        if(!scan.start()) dialog.setTitle(if(found.isEmpty()) "No se pudo buscar: activa la ubicacion o vincula en Ajustes" else "Carritos vinculados")
    }
    override fun onRequestPermissionsResult(requestCode:Int, permissions:Array<out String>, grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==71) {
            if(grantResults.isNotEmpty() && grantResults.all { it==PackageManager.PERMISSION_GRANTED }) chooseDevice(pickAfterPermission)
            else status.text="Permite Dispositivos cercanos para buscar el carrito"
        }
    }
    private fun loadCalibration() {
        state.power=prefs.getInt("power",state.power)
        state.minPwm=prefs.getInt("minPwm",state.minPwm)
        state.trim=prefs.getInt("trim",state.trim)
        state.spinPct=prefs.getInt("spinPct",state.spinPct)
        state.invertLeft=prefs.getBoolean("invertLeft",false)
        state.invertRight=prefs.getBoolean("invertRight",false)
        state.swapSides=prefs.getBoolean("swapSides",false)
    }
    private fun saveCalibration() {
        prefs.edit().putInt("power",state.power).putInt("minPwm",state.minPwm).putInt("trim",state.trim)
            .putInt("spinPct",state.spinPct).putBoolean("invertLeft",state.invertLeft)
            .putBoolean("invertRight",state.invertRight).putBoolean("swapSides",state.swapSides).apply()
    }
    /** Mueve un solo lado 1 s con la calibracion aplicada, para ver que rueda responde y hacia donde. */
    private fun pulse(left:Float,right:Float,what:String,info:TextView) {
        if(!controller.connected) { info.text="Conecta el Bluetooth primero (ruedas levantadas)"; return }
        ui.removeCallbacks(endTest)
        state.test=Pair(left,right); val (l,r)=state.motors(); controller.drive(l,r)
        info.text="$what: debe girar HACIA ADELANTE. Si gira al reves, marca invertir. Si gira la otra rueda, marca intercambiar."
        ui.postDelayed(endTest,1000)
    }
    private val endTest=Runnable { state.test=null; controller.stop() }
    private fun settings() {
        halt()
        val box=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(24),dp(8),dp(24),dp(8)) }
        fun title(t:String)=box.addView(TextView(this).apply {
            text=t; textSize=13f; typeface=Typeface.DEFAULT_BOLD; setPadding(0,dp(12),0,dp(2))
        })
        fun slider(min:Int,max:Int,value:Int,label:(Int)->String,set:(Int)->Unit) {
            val l=TextView(this).apply { text=label(value) }
            box.addView(l)
            box.addView(SeekBar(this).apply {
                this.max=max-min; progress=value-min
                setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s:SeekBar?,p:Int,fromUser:Boolean) { set(p+min); l.text=label(p+min); panel.invalidate() }
                    override fun onStartTrackingTouch(s:SeekBar?) {}
                    override fun onStopTrackingTouch(s:SeekBar?) {}
                })
            })
        }
        fun check(t:String,value:Boolean,set:(Boolean)->Unit)=box.addView(CheckBox(this).apply {
            text=t; isChecked=value; setOnCheckedChangeListener { _,c -> set(c) }
        })
        title("Potencia")
        slider(40,255,state.power,{ "Potencia maxima: ${it*100/255} %" }) { state.power=it }
        slider(0,100,state.spinPct,{ "Giro sobre su eje: $it % de la potencia" }) { state.spinPct=it }
        title("Arranque de los motores")
        slider(0,200,state.minPwm,{ "PWM minimo: $it (sube hasta que la rueda arranque sin zumbar)" }) { state.minPwm=it }
        title("Ir derecho")
        slider(-30,30,state.trim,{ when {
            it>0 -> "Frena la rueda derecha $it % (si el carrito se va hacia la izquierda)"
            it<0 -> "Frena la rueda izquierda ${-it} % (si el carrito se va hacia la derecha)"
            else -> "Correccion: 0 % (sin corregir)" } }) { state.trim=it }
        title("Prueba de motores (ruedas levantadas)")
        val info=TextView(this).apply { text="Toca un boton: esa rueda gira 1 segundo hacia adelante."; textSize=12f }
        val tests=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        tests.addView(Button(this).apply { text="Rueda izquierda"; isAllCaps=false; setOnClickListener { pulse(1f,0f,"Rueda IZQUIERDA",info) } },LinearLayout.LayoutParams(0,-2,1f))
        tests.addView(Button(this).apply { text="Rueda derecha"; isAllCaps=false; setOnClickListener { pulse(0f,1f,"Rueda DERECHA",info) } },LinearLayout.LayoutParams(0,-2,1f))
        tests.addView(Button(this).apply { text="Ambas"; isAllCaps=false; setOnClickListener { pulse(1f,1f,"AMBAS ruedas",info) } },LinearLayout.LayoutParams(0,-2,1f))
        box.addView(tests); box.addView(info)
        check("Invertir rueda izquierda",state.invertLeft) { state.invertLeft=it }
        check("Invertir rueda derecha",state.invertRight) { state.invertRight=it }
        check("Intercambiar izquierda y derecha (OUT1/2 <-> OUT3/4)",state.swapSides) { state.swapSides=it }
        box.addView(TextView(this).apply {
            textSize=12f; setPadding(0,dp(10),0,0)
            text="Carrito de 3 ruedas: 2 motrices + rueda loca. Gira frenando la rueda interior; sin acelerar, gira sobre su eje.\nAl soltar se envia STOP."
        })
        AlertDialog.Builder(this).setTitle("Potencia y calibracion")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Guardar",null)
            .setOnDismissListener { ui.removeCallbacks(endTest); state.test=null; controller.stop(); saveCalibration() }
            .show()
    }
    override fun onResume() { super.onResume(); foreground=true }
    override fun onPause() { foreground=false; halt(); super.onPause() }
    override fun onStop() {
        closePicker()
        controller.disconnect(); connecting=false; panel.connected=false
        connect.isEnabled=true; connect.text="BLUETOOTH"; status.text="Pulsa Bluetooth para conectar"
        super.onStop()
    }
    override fun onDestroy() { ui.removeCallbacks(ticker); controller.destroy(); super.onDestroy() }
}
