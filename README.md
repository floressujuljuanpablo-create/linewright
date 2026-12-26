<img src="docs/icon.png" width="96" align="left" alt="">

# Linewright

**A production line planner for [Create](https://modrinth.com/mod/create)** · NeoForge · Minecraft 1.21.1 · English and Spanish

Pick an item and how many you need. Linewright draws the whole line: every step, every machine, the speed, the stress and the raw materials, and tells you where each material comes from.

![The drawing board](docs/board.png)

![A sheet mounted on a wall](docs/wall.png)

## Requirements

| | Version |
|---|---|
| Minecraft | 1.21.1 |
| NeoForge | 21.1.219 or newer |
| Create | 6.0.10 or newer |
| JEI | optional: with it, each step shows its animated recipe |

Install it on the client **and** on the server.

## How to use it

1. Craft a **Plan Tube**: a paper in the center, copper sheets above and below, leather on both sides. Right-click to open the drawing board.
2. Type what you want to make. Hover a card to see how it is made or where to get it; click it to pick another recipe.
3. **Save** keeps the line in the tube (up to 20). **Print** draws it on a Workshop Sheet, which uses one paper from the tube.
4. Use the sheet on a wall to mount it. Right-click it to resize it and to mark the steps you have already built.

Linewright reads the recipes loaded in your game, so it also plans with the ones added by other mods and datapacks. The "how to get it" notes cover vanilla, Create and some addons.

## Building

With Java 21: `./gradlew build`. The jar ends up in `build/libs`.

## License

LGPL-3.0 (see `COPYING.LESSER` and `COPYING`). The bundled Noto Sans font uses the SIL Open Font License. Linewright is not an official Create or JEI project.

---

## En español

**Planificador de líneas de producción para Create.** Eliges un objeto y cuántos necesitas, y Linewright dibuja la línea completa: los pasos, las máquinas, la velocidad, el estrés y los materiales, y te dice de dónde sale cada cosa.

1. Fabrica un **portaplanos**: papel en el centro, láminas de cobre arriba y abajo, cuero a los lados. Clic derecho para abrir la mesa de dibujo.
2. Escribe qué quieres producir. Pasa el ratón por una ficha para ver cómo se hace; haz clic para elegir otra receta.
3. **Guardar** deja la línea en el portaplanos (caben 20). **Imprimir** la dibuja en una lámina y gasta un papel.
4. Usa la lámina en una pared para montarla. Clic derecho para cambiar su tamaño y marcar los pasos que ya construiste.

Va en el cliente y en el servidor. JEI es opcional.
