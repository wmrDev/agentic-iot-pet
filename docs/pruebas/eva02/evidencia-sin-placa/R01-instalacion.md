# R01 · Instalar Pet IoT sin la placa

Revisión de producto `48662cb` (2 de diciembre de 2026). Se necesita JDK 17 y, para generar la APK, Android SDK con la plataforma 36 y las herramientas de compilación. Usa el Gradle Wrapper del repositorio.

## Android

1. Clona el repositorio y abre una terminal en la raíz.

   ```sh
   git clone https://github.com/wmrDev/agentic-iot-pet.git
   cd agentic-iot-pet
   git checkout --detach 48662cb
   ./gradlew :androidApp:assembleDebug
   ```

   En Windows usa `.\gradlew.bat :androidApp:assembleDebug`. Si gradle no encuentra el SDK, define `ANDROID_HOME` o usa el `local.properties` generado por Android Studio.

2. Conecta el teléfono con un cable de datos, activa la depuración USB y acepta la autorización en el teléfono. Comprueba el estado `device` con `adb devices`.
3. Instala la APK. Si Android indica que la firma difiere de la app existente, conserva esa instalación y usa una compilación de prueba con identificador separado.

   ```sh
   adb install apps/androidApp/build/outputs/apk/debug/androidApp-debug.apk
   ```

4. Abre **Pet IoT**, crea un usuario local y llega a **Conexión al dispositivo**. En el Galaxy se instaló una variante con identificador `io.github.wmrdev.petiot.review` y nombre **Pet IoT (prueba)** para conservar la app anterior.
5. Puedes abrir **Escanear** y elegir **No permitir**. Queda disponible el campo **Contenido del QR**. Para el emparejamiento real necesitarás una oferta vigente de la placa y ambos equipos en la misma red Wi-Fi.

## Windows

En el mismo clon, desde PowerShell y con JDK 17, ejecuta:

```powershell
.\gradlew.bat :desktopApp:run --console=plain
```

Comprueba que se abre **Pet IoT** y aparece el acceso local. La [ejecución de CI en Windows](https://github.com/wmrDev/agentic-iot-pet/actions/runs/46891433007) terminó correctamente e incluye `:desktopApp:compileKotlin`. El arranque interactivo de esta revisión en Windows queda pendiente.

## Evidencia

- [Registro del Galaxy](android/pet-iot-galaxy-registro.png)
- [Conexión en el Galaxy](android/pet-iot-galaxy-conexion.png)
- [Cámara denegada](android/camara-denegada.png)
- [Entrada inválida rechazada](android/qr-invalido.png)
- [Ficha de verificación](verificacion.md)
