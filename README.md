# RUSH // RC — Carrito Kotlin

Aplicación Android nativa en Kotlin para controlar un carrito con **ESP32 DevKit V1 + L298N** mediante Bluetooth clásico (SPP).

![Interfaz de control](preview-hud.png)

## Controles
- Pedales de avance y reversa a la izquierda; joystick proporcional a la derecha.
- Control simultáneo con dos dedos y modo alternativo de flechas.
- Potencia máxima ajustable y botón DETENER.
- Diseño HUD con controles ámbar, turquesa y rosa.
- Al soltar un control se envía STOP; otro dedo que siga pulsado puede retomar movimiento en el siguiente ciclo.
- DETENER, cambiar de modo y salir de la app limpian los gestos.
- Sin reconexión ni reanudación automática después de perder Bluetooth.

## Requisitos
- Android 6.0 (API 23) o superior, con Bluetooth clásico.
- ESP32 clásico compatible con SPP, como DevKit V1. Este firmware y mapa de pines no están preparados para ESP32-C3/S3.
- Android SDK 36, JDK 17 o compatible con Gradle 9.3.1 y Android Gradle Plugin 9.1.0.
- El proyecto usa el soporte Kotlin integrado de AGP y no necesita Flutter.

## Compilar e instalar
Clona el repositorio y configura la ubicación de Android SDK mediante Android Studio, la variable ANDROID_HOME o un archivo local.properties (no se versiona).

Ejemplo de local.properties en Windows:
```properties
sdk.dir=C:/Users/TU_USUARIO/AppData/Local/Android/sdk
```

En PowerShell:
```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
.\gradlew.bat installDebug
adb shell am start -n com.example.carritonativo/.MainActivity
```

Para instalar con installDebug, conecta el teléfono por USB y autoriza la depuración USB.
La APK se genera en app/build/outputs/apk/debug/app-debug.apk.
El nombre instalado es **Carrito Kotlin**, paquete com.example.carritonativo.

## Firmware y conexión
El firmware compatible está en [firmware/carrito_esp32/carrito_esp32.ino](firmware/carrito_esp32/carrito_esp32.ino).

1. Carga el .ino en el ESP32 mediante Arduino IDE o Arduino CLI.
2. En Android, vincula **Carrito_ESP32_BT** desde los ajustes Bluetooth.
3. Abre la app, pulsa BLUETOOTH, permite Dispositivos cercanos y selecciona el ESP32.
4. Realiza la primera prueba con las ruedas levantadas.

Ejemplo Arduino CLI, tras instalar el paquete esp32 de Espressif:
```powershell
arduino-cli compile --fqbn esp32:esp32:esp32doit-devkit-v1 firmware/carrito_esp32
arduino-cli upload -p COM5 --fqbn esp32:esp32:esp32doit-devkit-v1 firmware/carrito_esp32
```
Sustituye COM5 por el puerto real. El firmware se compiló con Arduino-ESP32 2.0.17.

## Conexiones
| ESP32 | L298N |
|---|---|
| GPIO25 | ENA |
| GPIO26 | IN1 |
| GPIO27 | IN2 |
| GPIO33 | ENB |
| GPIO32 | IN3 |
| GPIO23 | IN4 |
| GND | GND |

Motor izquierdo: OUT1/OUT2. Motor derecho: OUT3/OUT4.
Retira los puentes ENA y ENB; no confundirlos con 5V-EN.
Une las masas del ESP32, driver y batería. Alimenta el ESP32 por USB o por una fuente regulada adecuada para su placa. Los motores requieren su fuente apropiada; no se alimentan desde GPIO ni 3V3.
VN es GPIO39, no VIN. No conectes la batería directamente al ESP32 sin verificar tensión y regulación.
Para impedir movimientos durante reset se recomiendan resistencias de 10 kΩ de ENA y ENB a GND.

## Protocolo y parada
SPP UUID: 00001101-0000-1000-8000-00805f9b34fb.
Texto ASCII terminado en salto de línea:
- HELLO → carrito-esp32-bt-v1. Detiene e inicia una sesión.
- D secuencia izquierda derecha → OK secuencia.
- Velocidades enteras entre -255 y 255; secuencia positiva creciente.
- La primera orden debe ser D 1 0 0.
- Se envían comandos periódicos cada 120 ms, con una solicitud en vuelo.
- La app cierra la conexión si no obtiene confirmación en 600 ms.
- El firmware corta las salidas al desconectar o tras 700 ms sin comandos válidos.
- Pausa de 180 ms antes de invertir polaridad; STOP deshabilita motores, no aplica freno eléctrico activo.

## Verificación
Cuatro pruebas unitarias cubren mezcla proporcional, dos dedos y liberación, STOP, reversa, límites y zona muerta.
La APK se compiló, instaló y revisó visualmente en Android. El firmware se cargó y se verificó su arranque.
La estabilidad de Bluetooth y los motores depende también de la alimentación y del cableado; cambiar la app no corrige caídas de tensión del ESP32.

## Referencias
- [Bluetooth Android](https://developer.android.com/develop/connectivity/bluetooth/connect-bluetooth-devices)
- [Gestos multitáctiles](https://developer.android.com/develop/ui/views/touch-and-input/gestures/multi)
- [Bluetooth ESP32](https://docs.espressif.com/projects/arduino-esp32/en/latest/api/bluetooth.html)
