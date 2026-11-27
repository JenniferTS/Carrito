/*
 ESP32 DevKit V1 + L298N. Bluetooth clasico: Carrito_ESP32_BT.
 ENA=25 IN1=26 IN2=27 ENB=33 IN3=32 IN4=23. GND comun.
 Rueda derecha en OUT1/OUT2, izquierda en OUT3/OUT4 (ver LEFT_ON_B).
 Retirar jumpers ENA/ENB. Obligatorio: 10k de ENA y ENB a GND
 (el software no controla los pines durante reset/boot del ESP32).
 Probar con ruedas levantadas. Motores con bateria, ESP32 por USB.
 Arduino IDE: DOIT ESP32 DEVKIT V1 o ESP32 Dev Module.
 Protocolo ASCII por lineas: HELLO -> carrito-esp32-bt-v1
 D secuencia izquierda derecha -> OK secuencia. Valores -255..255.
 Primera orden debe ser 0 0. Parada tras 1000 ms sin comandos.
*/
#include <Arduino.h>
#include <BluetoothSerial.h>
#include <stdlib.h>
#include <errno.h>
#include <driver/gpio.h>
#if !defined(CONFIG_BT_SPP_ENABLED)
#error Esta placa requiere Bluetooth clasico SPP: seleccionar ESP32 clasico.
#endif
const int ENA=25, IN1=26, IN2=27, ENB=33, IN3=32, IN4=23;
// Carrito de 3 ruedas: dos motrices + rueda loca adelante. Cableado real (probado):
//   OUT1/OUT2 (canal A) = rueda DERECHA, montada al reves -> signo -1
//   OUT3/OUT4 (canal B) = rueda IZQUIERDA                 -> signo +1
// La app siempre manda "D seq izquierda derecha"; aqui se traduce a cada canal.
// Si recableas un motor, ajusta estos valores (signo 1 normal, -1 invertido).
const bool LEFT_ON_B=true;
const int A_SIGN=-1, B_SIGN=1;
// Sin ordenes durante este tiempo se paran los motores (tolera picos normales de Bluetooth).
const unsigned long COMMAND_TIMEOUT_MS=1000;
// Corre antes de setup(): pines en LOW con llamadas ESP-IDF directas
// (pinMode de Arduino aun no esta inicializado en esta etapa).
struct SafePins {
  SafePins() {
    for(int pin : {ENA,IN1,IN2,ENB,IN3,IN4}) {
      gpio_set_level((gpio_num_t)pin,0);
      gpio_set_direction((gpio_num_t)pin,GPIO_MODE_OUTPUT);
      gpio_set_level((gpio_num_t)pin,0);
    }
  }
} safePins;
BluetoothSerial SerialBT;
char line[96]; size_t used=0;
bool overflow=false, wasConnected=false, armed=false;
unsigned long lastCommand=0, lastSequence=0;
int appliedLeft=0, appliedRight=0, targetLeft=0, targetRight=0;
int lastLeftSign=0, lastRightSign=0;
unsigned long leftStopped=0, rightStopped=0;

// Velocidad 0: pin EN en LOW digital firme (pinMode libera el canal LEDC).
void setEn(int pin,int speed) {
  if(speed<=0) { pinMode(pin,OUTPUT); digitalWrite(pin,LOW); }
  else analogWrite(pin,speed);
}
int sgn(int v) { return v>0?1:v<0?-1:0; }
// Un lado del puente: si cambia el sentido, EN a LOW antes de mover INx.
void side(int en,int ina,int inb,int oldV,int v) {
  if(sgn(v)!=sgn(oldV)) {
    setEn(en,0);
    digitalWrite(ina,v>0); digitalWrite(inb,v<0);
  }
  if(v!=0) setEn(en,abs(v));
}
void outputs(int left,int right) {
  if(left==appliedLeft && right==appliedRight) {
    // Sin cambios: no reiniciar el PWM. Parado: reafirmar todo en LOW.
    if(left==0 && right==0) for(int pin : {ENA,IN1,IN2,ENB,IN3,IN4}) digitalWrite(pin,LOW);
    return;
  }
  if(appliedLeft!=0 && left==0) leftStopped=millis();
  if(appliedRight!=0 && right==0) rightStopped=millis();
  if(left!=0) lastLeftSign=left>0?1:-1;
  if(right!=0) lastRightSign=right>0?1:-1;
  int a=LEFT_ON_B?right:left, b=LEFT_ON_B?left:right;
  int oldA=LEFT_ON_B?appliedRight:appliedLeft, oldB=LEFT_ON_B?appliedLeft:appliedRight;
  side(ENA,IN1,IN2,oldA*A_SIGN,a*A_SIGN);
  side(ENB,IN3,IN4,oldB*B_SIGN,b*B_SIGN);
  appliedLeft=left; appliedRight=right;
}
void stopMotors() { targetLeft=targetRight=0; outputs(0,0); }
bool opposite(int v,int sign) { return v!=0 && sign!=0 && (v>0?1:-1)!=sign; }
void applyTargets() {
  if(opposite(targetLeft,appliedLeft>0?1:appliedLeft<0?-1:0) ||
     opposite(targetRight,appliedRight>0?1:appliedRight<0?-1:0)) outputs(0,0);
  bool waitLeft=opposite(targetLeft,lastLeftSign) && millis()-leftStopped<180;
  bool waitRight=opposite(targetRight,lastRightSign) && millis()-rightStopped<180;
  if(!waitLeft && !waitRight) outputs(targetLeft,targetRight);
}
bool number(char *&p,long &value) {
  if(*p=='\0') return false;
  errno=0; char *end;
  value=strtol(p,&end,10);
  if(end==p || errno==ERANGE) return false;
  p=end; return true;
}
void command() {
  if(strcmp(line,"HELLO")==0) {
    stopMotors(); armed=false; lastSequence=0;
    SerialBT.println("carrito-esp32-bt-v1"); return;
  }
  char *p=line; long seq,left,right;
  bool valid=*p++=='D';
  if(valid) valid=*p++==' ';
  if(valid) valid=number(p,seq);
  if(valid) valid=*p++==' ';
  if(valid) valid=number(p,left);
  if(valid) valid=*p++==' ';
  if(valid) valid=number(p,right);
  if(valid) valid=*p=='\0';
  if(!valid || seq<=0 || (unsigned long)seq<=lastSequence ||
     left < -255 || left > 255 || right < -255 || right > 255 ||
     (!armed && (left!=0 || right!=0))) {
    stopMotors(); armed=false; SerialBT.println("ERR"); return;
  }
  armed=true; lastSequence=seq; lastCommand=millis();
  targetLeft=left; targetRight=right;
  if(left==0 && right==0) stopMotors(); else applyTargets();
  SerialBT.print("OK "); SerialBT.println(seq);
}
void setup() {
  for(int pin : {ENA,IN1,IN2,ENB,IN3,IN4}) {
    pinMode(pin,OUTPUT); digitalWrite(pin,LOW);
  }
  Serial.begin(115200);
  if(!SerialBT.begin("Carrito_ESP32_BT")) {
    Serial.println("Error Bluetooth");
    while(true) { stopMotors(); delay(1000); }
  }
  Serial.println("Carrito_ESP32_BT listo. Vincular desde Ajustes de Android.");
}
void loop() {
  bool connected=SerialBT.hasClient();
  if(!connected) {
    stopMotors();
    armed=false; used=0; overflow=false; lastSequence=0;
    while(SerialBT.available()) SerialBT.read();
  } else {
    if(!wasConnected) { stopMotors(); armed=false; used=0; overflow=false; lastSequence=0; }
    // Limitar bytes por ciclo para que el watchdog siempre se ejecute.
    for(int count=0;count<128 && SerialBT.available();count++) {
      char c=(char)SerialBT.read();
      if(c=='\r') continue;
      if(c=='\n') {
        if(!overflow) { line[used]='\0'; command(); }
        else { stopMotors(); armed=false; SerialBT.println("ERR"); }
        used=0; overflow=false;
      } else if(!overflow) {
        if(used<sizeof(line)-1) line[used++]=c;
        else { overflow=true; stopMotors(); armed=false; }
      }
    }
    if(millis()-lastCommand>=COMMAND_TIMEOUT_MS) { stopMotors(); armed=false; }
    else if(armed) applyTargets();
    else stopMotors();
  }
  wasConnected=connected;
  delay(1);
}
