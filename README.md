# Ruido Blanco

App Android liviana que genera ruidos para dormir o concentrarse, sin archivos de audio:
todo se sintetiza en el celular, así que suena sin cortes por horas.

**Sonidos:** 432 Hz (suave, puro o binaural), ruido blanco, rosa y marrón, ventilador,
secadora de ropa, secadora de pelo, lavadora, lluvia, lluvia en techo, olas del mar,
cabina de avión y latido de corazón. Se pueden mezclar, cada uno con su volumen.

**Mis mezclas:** la mezcla armada se guarda con un nombre (por ejemplo "Dormir Hectitor") y suena con un toque.

**Duración:** 30 min, 1, 2, 5, 8, 10 o 12 horas, sin parar, o los minutos exactos que quieras (hasta 24 h).
Al final baja suave durante 90 segundos.

**Notificación:** pausar o reanudar, pasar a la siguiente mezcla guardada, detener y cuenta regresiva en vivo.

Sigue sonando con la pantalla apagada (servicio en primer plano con notificación y controles),
se pausa en llamadas y al desconectar los audífonos.

## Compilar

Cada push a `main` compila el APK en GitHub Actions y lo publica en **Releases**.
Si falla, el error queda en la rama `build-logs` (archivo `ultimo-error.log`).
La firma es fija y vive solo en los secretos del repo (`KEYSTORE_B64`: el archivo .jks en base64; `KEYSTORE_PASSWORD`: su contraseña; alias `ruidoblanco`). Sin esos secretos el workflow no compila ni publica nada.
