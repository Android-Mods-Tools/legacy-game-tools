# Legacy Game Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/legacy-game-tools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/legacy-game-tools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/legacy-game-tools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/legacy-game-tools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/legacy-game-tools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/legacy-game-tools/releases/latest)
![Android 16+](https://img.shields.io/badge/Android-16%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · Español

**Requisitos:** dispositivo ARM64 con root ejecutando Android 16 (API 36) o superior y un framework compatible con `Xposed API 102`, como Vector.

Legacy Game Tools es un módulo de compatibilidad que corrige los cierres inmediatos al iniciar las demos de D4DJ D4U y SEKAI en versiones modernas de Android. Puede activarse por separado para cada juego, y SEKAI también incluye opciones de vida y reducción de esperas.

## Juegos compatibles

| Juego | Versión compatible | Nombre del paquete |
| --- | --- | --- |
| Demo de D4DJ D4U | 1.2.1 / code 8 | `com.bushiroad.d4djddedition` |
| Demo de SEKAI | 1.0.0 / code 200005 | `com.sega.pjsekai.re` |

La corrección de inicio solo se aplica a las compilaciones específicas `arm64-v8a` del motor Unity incluidas en estas demos; no aplica a otras apps con el mismo nombre, versiones completas ni otras compilaciones del motor.

Puedes guardar ajustes en Legacy Game Tools antes de instalar el juego; con el juego seleccionado en el framework, se aplicarán desde el primer inicio tras la instalación.

## Funciones principales

### Corrección de compatibilidad de inicio (ambos juegos)

Las versiones antiguas de Unity pueden quedarse sin espacio en su tabla de seguimiento de memoria y fallar cuando Android distribuye las asignaciones en un rango amplio de direcciones. El módulo solo registra las direcciones que no caben en la tabla original, mientras el propio juego sigue asignando y liberando memoria.

### Opciones para la demo de SEKAI

Requieren **1.0.0 / code 200005** con **Activar corrección de compatibilidad** activada y surten efecto en el siguiente inicio del proceso del juego:

- **[IDs de BPM alfanuméricos de dos caracteres](sekai-bpm.md)** se habilitan automáticamente junto con la corrección de inicio para leer IDs como `0A` y `ZZ` sin alterar valores de BPM, tiempos de notas ni audio.
- **Evitar pérdida de vida durante los directos** (activado por defecto) solo bloquea la reducción de vida, manteniendo los fallos (miss), puntuación, combos y recuperación. Terminar una canción y llegar a la pantalla de resultados sigue sin verificarse en un dispositivo físico. [Detalles de la protección de vida](sekai-life.md)

**[Reducción de esperas en la pantalla de título y al iniciar el directo](sekai-flow.md)** cuenta con dos interruptores independientes (ambos activados por defecto) sin alterar carga de datos, autenticación ni sincronización entre música y notas:

- **Tocar para omitir el saludo del título** permite avanzar tocando mientras la voz está en cola o reproduciéndose, sin esperar a que termine.
- **Acortar transiciones blancas al iniciar el directo** elimina el retraso previo al fundido blanco preservando su duración y partículas; en modo individual, una vez listo el audio, confirma que hayan finalizado tanto el fundido como la transición propia del juego para terminar la espera fija de 6 segundos en el fotograma siguiente (si no puede confirmarlo, espera los ~6 segundos habituales).

### Controles, apariencia y licencias

- Cada tarjeta de juego permite preconfigurar, consultar el estado de la corrección en el último inicio y abrir juegos instalados con **Abrir juego**.
- Activa **Material You (Dynamic Color)** en la interfaz Material 3 para adaptar los colores al fondo de pantalla (si está desactivado o no es compatible, usa el tema azul estándar).
- La vista a pantalla completa **Licencias de código abierto** lista licencias y avisos de la app y componentes, con búsqueda por nombre, licencia o ID y copia de texto.

## Idiomas compatibles

La aplicación es compatible con los 10 idiomas y se integra con los ajustes de idioma por aplicación de Android 13+ (`android:localeConfig`):

- 日本語 (`ja`)
- English (`en`)
- 한국어 (`ko`)
- 简体中文 (`zh-CN`)
- 繁體中文 (`zh-TW`)
- Русский (`ru`)
- Português (Brasil) (`pt-BR`)
- Bahasa Indonesia (`id`)
- Türkçe (`tr`)
- Español (`es`)

## Seguridad y rendimiento

### Protección contra fallos (CrashGuard)

No cuenta fallos mientras la corrección está desactivada. Si un juego falla al iniciar tres veces seguidas con la corrección activada, CrashGuard pausa automáticamente sus hooks de compatibilidad a partir del siguiente inicio. Comprueba `ApplicationExitInfo` para no contar cierres normales como fallos e ignora intentos previos si pasaron más de 10 minutos desde el inicio anterior.

Si la app muestra **Pausado por protección contra fallos**, selecciona **Restablecer protección contra fallos** para ese juego y confirma; los hooks volverán a activarse en el siguiente inicio. También se restablece automáticamente al cambiar el módulo, el juego o la compilación del sistema.

### Detección dinámica de hooks y caché

La búsqueda en segundo plano del gestor de foco de ventana de Unity solo se ejecuta cuando **Tocar para omitir el saludo del título** está activada en SEKAI y se almacena en caché por APK del juego, versión del módulo y compilación del sistema.

### Primer desbloqueo tras el arranque

Los hooks que requieren ajustes o caché esperan el [primer desbloqueo tras el arranque](first-unlock.md) mediante el evento de Android, sin sondeo ni servicio residente; volver a bloquear la pantalla no repite la inicialización.

### Optimización de tamaño y recarga en caliente

Las compilaciones de lanzamiento usan R8 para reducir el uso de memoria DEX en el proceso del juego, empaquetan bibliotecas nativas solo para `arm64-v8a` y conservan únicamente los 10 idiomas compatibles (`en`, `ja`, `ko`, `zh-rCN`, `zh-rTW`, `ru`, `pt-rBR`, `in`, `tr`, `es`).

Una vez que el juego carga la biblioteca nativa de compatibilidad, el módulo rechaza recargas en caliente; cierra completamente el juego y vuelve a abrirlo para aplicar una actualización.

## Instalación y uso

1. Instala el APK de lanzamiento firmado desde [GitHub Releases](https://github.com/Android-Mods-Tools/legacy-game-tools/releases) o [Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager).
2. En tu dispositivo con root, activa Legacy Game Tools en Vector u otro framework compatible con `Xposed API 102`, seleccionando únicamente las dos demos indicadas (SystemUI y el framework del sistema no son necesarios).
3. En Legacy Game Tools, asegúrate de que **Activar corrección de compatibilidad** esté encendida para el juego y ajusta las opciones de SEKAI si lo deseas.
4. Si el juego está abierto, ciérralo por completo y vuelve a abrirlo. No es necesario modificar el APK, los datos guardados ni reiniciar el dispositivo.

**Para desactivarlo**, apaga **Activar corrección de compatibilidad** para ese juego o desactiva el módulo en el framework y reinicia el juego; no hace falta borrar los datos del juego.

## Verificación y limitaciones

Los servicios en línea de ambas demos han finalizado. El módulo no restaura conectividad con servidores ni distribuye datos de juego; no se garantiza el progreso más allá de las pantallas de red ni la funcionalidad completa.

Comportamiento verificado en un **Galaxy S26 Ultra con Android 17**:

| Juego | Comportamiento verificado |
| --- | --- |
| D4DJ D4U | Llegó hasta la pantalla de espera de red (Connecting…). |
| SEKAI | Mostró el aviso inicial; tocar durante el saludo abrió el menú de directos e inició una sesión tras la transición blanca. [Notas de prueba en dispositivo](sekai-flow-validation.md) |

Otras versiones del sistema operativo y dispositivos no están verificados. Legacy Game Tools es un módulo no oficial sin afiliación con los titulares de derechos de los juegos.

## Licencia y documentación relacionada

Legacy Game Tools se distribuye bajo la [MIT License](../LICENSE) y no incluye binarios de juegos, imágenes, audio ni bibliotecas de Unity.

### Documentación para desarrolladores

- [Análisis del fallo de inicio e implementación](development.md)
- [Entorno de compilación](build-environment.md)
- [Proceso de firma y lanzamiento](releasing.md)
- [Optimizaciones de CPU/memoria y cobertura de pruebas](efficiency.md)

## Apoya el desarrollo

Si este proyecto te resulta útil, puedes apoyar mi trabajo a través de [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Apoya el desarrollo](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
