# MandoBT-Pro

Teléfono Android (9 o superior) como mando, teclado y mouse para PC u otro teléfono.

- Bluetooth: ver app (☰ > Hacer visible / Conectar).
- USB con la PC: activa Depuración USB, conecta el cable y abre MandoBT-Pro.exe.
  El mando virtual de la PC necesita el driver ViGEmBus (teclado y mouse no).

La compilación se hace sola en GitHub (pestaña Actions): MandoBT-Pro-APK y MandoBT-Pro-PC.

## Actualizaciones automáticas
Cada vez que GitHub compila, publica una versión (Releases, etiqueta v1.0.N) con MandoBT-Pro.apk.
La app, al abrirse, busca esa versión y pregunta si quieres actualizar.
- El repositorio debe ser público.
- El archivo debug.keystore debe estar en la raíz del repositorio (es la clave que firma todas las versiones).
