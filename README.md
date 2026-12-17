# SMP Plugins — Minecraft 1.12.2

Plugins diseñados exclusivamente para **Paper 1.12.2** y **Java 8**.

## Plugins
- **SMP-Core:** ELO por kills, penalización por muerte, anti-farmeo por pareja de jugadores, tiers LT5 → HT1, estadísticas, etiqueta sobre la cabeza y economía.
- **SMP-Shop:** tienda GUI, compra de objetos, venta de objetos configurados y comandos /shop y /sell.

## Instalación
1. Usa Paper 1.12.2 con Java 8.
2. Compila el proyecto con `mvn clean package` o descarga el artefacto de GitHub Actions.
3. Coloca ambos JAR en la carpeta `plugins`.
4. Inicia el servidor. SMP-Core debe cargarse junto a SMP-Shop (dependencia declarada).

## Comandos
- `/elo`, `/stats [jugador]`, `/topelo`
- `/bal`, `/pay <jugador> <cantidad>`
- `/shop`, `/sell`
- `/smp` recarga la configuración (OP).

## Configuración
Los umbrales de ELO, puntos por kill/muerte, anti-farmeo, etiqueta y saldo inicial están en `plugins/SMP-Core/config.yml`.
Los precios de compra y venta están en `plugins/SMP-Shop/config.yml`.

Los datos de estadísticas y economía se guardan en YAML dentro de la carpeta de cada plugin. El top actual lista jugadores conectados.

## Build
`mvn -B clean package` con JDK 8. GitHub Actions compila y publica el ZIP de artefactos en cada push a main.