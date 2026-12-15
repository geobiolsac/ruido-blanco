# Ruido Blanco

App Android liviana que genera ruidos para dormir o concentrarse, sin archivos de audio:
todo se sintetiza en el celular, así que suena sin cortes por horas.

**Sonidos:** 432 Hz (suave, puro o binaural), ruido blanco, rosa y marrón, ventilador,
secadora de ropa, secadora de pelo, lavadora, lluvia, olas del mar y cabina de avión.
Se pueden mezclar, cada uno con su volumen.

**Duración:** 1, 2, 5, 8, 10 o 12 horas, o sin parar. Al final baja suave durante 90 segundos.

Sigue sonando con la pantalla apagada (servicio en primer plano con notificación y controles),
se pausa en llamadas y al desconectar los audífonos.

## Compilar

Cada push a `main` compila el APK en GitHub Actions y lo publica en **Releases**.
Si falla, el error queda en la rama `build-logs` (archivo `ultimo-error.log`).
La firma es fija: con el secreto `KEYSTORE_PASSWORD` se usa `keystore/ruidoblanco.jks` (se crea solo en la primera compilación, cifrado con ese secreto). Sin el secreto se usa la firma de prueba `keystore/prueba.jks`. Al pasar de la de prueba a la definitiva hay que desinstalar una vez.
