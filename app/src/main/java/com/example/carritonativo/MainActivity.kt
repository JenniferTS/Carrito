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
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        controller=BluetoothController { connected,message ->
            connecting=false; panel.clear(); panel.connected=connected
            status.text=message; status.setTextColor(if(connected) mint else Color.rgb(175,190,208))
            connect.text=if(connected) "DESCONECTAR" else "BLUETOOTH"; connect.isEnabled=true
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
            if(controller.connected || connecting) {
                controller.disconnect(); connecting=false; panel.connected=false
                status.text="Desconectado"; connect.text="BLUETOOTH"
            } else chooseDevice()
        }
        header.addView(connect)
        header.addView(button("POTENCIA") { settings() })
        header.addView(button("DETENER") { halt() }.apply { setTextColor(Color.rgb(255,101,119)) })
        root.addView(header)
        status=TextView(this).apply {
            text="Vincula Carrito_ESP32_BT en los ajustes Bluetooth"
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
    private fun halt() { if(::panel.isInitialized) panel.clear(); controller.stop() }
    private fun chooseDevice() {
        if(Build.VERSION.SDK_INT>=31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT),71); return
        }
        try {
            val bt=getSystemService(BluetoothManager::class.java)?.adapter
            if(bt==null) { status.text="Este telefono no tiene Bluetooth"; return }
            if(!bt.isEnabled) {
                status.text="Activa Bluetooth y vincula Carrito_ESP32_BT"
                startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); return
            }
            val devices=bt.bondedDevices.sortedBy{if(it.name=="Carrito_ESP32_BT") 0 else 1}
            val labels=devices.map{(it.name ?: "Dispositivo")+"\n"+it.address}.toTypedArray()
            val dialog=AlertDialog.Builder(this).setTitle("Selecciona Carrito_ESP32_BT")
                .setNegativeButton("Cancelar",null)
                .setNeutralButton("Ajustes Bluetooth") { _,_ ->
                    startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                }
            if(devices.isEmpty()) dialog.setMessage("Primero vincula Carrito_ESP32_BT en Ajustes Bluetooth.")
            else dialog.setItems(labels) { _,which ->
                connecting=true; connect.isEnabled=false; panel.clear(); status.text="Conectando a Carrito_ESP32_BT..."
                controller.connect(bt,devices[which].address)
            }
            dialog.show()
        } catch(e:Exception) { status.text=e.message ?: "No se pudo abrir Bluetooth" }
    }
    override fun onRequestPermissionsResult(requestCode:Int, permissions:Array<out String>, grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==71) {
            if(grantResults.isNotEmpty() && grantResults[0]==PackageManager.PERMISSION_GRANTED) chooseDevice()
            else status.text="Permite Dispositivos cercanos para conectar Bluetooth"
        }
    }
    private fun settings() {
        halt()
        val box=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(24),dp(12),dp(24),dp(12)) }
        val label=TextView(this).apply { text="Potencia maxima: ${state.power*100/255} %" }
        val slider=SeekBar(this).apply {
            max=255; progress=state.power
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s:SeekBar?,p:Int,fromUser:Boolean) {
                    state.power=p; panel.invalidate(); label.text="Potencia maxima: ${p*100/255} %"
                }
                override fun onStartTrackingTouch(s:SeekBar?) {}
                override fun onStopTrackingTouch(s:SeekBar?) {}
            })
        }
        box.addView(label); box.addView(slider)
        box.addView(TextView(this).apply { text="Bluetooth: Carrito_ESP32_BT\nPedales izquierdos + direccion derecha.\nAl soltar se envia STOP; otro dedo puede continuar." })
        AlertDialog.Builder(this).setTitle("Potencia y control").setView(box).setPositiveButton("Listo",null).show()
    }
    override fun onResume() { super.onResume(); foreground=true }
    override fun onPause() { foreground=false; halt(); super.onPause() }
    override fun onStop() {
        controller.disconnect(); connecting=false; panel.connected=false
        connect.isEnabled=true; connect.text="BLUETOOTH"; status.text="Pulsa Bluetooth para conectar"
        super.onStop()
    }
    override fun onDestroy() { ui.removeCallbacks(ticker); controller.destroy(); super.onDestroy() }
}
