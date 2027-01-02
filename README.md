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

### Know what is missing

![The materials list](docs/materials.png)

The **missing** button opens the materials list: it compares the line with what you carry and says what is left to gather. To count a chest, barrel, vault or tank too, sneak and right-click it with the tube (up to 32). Parts you already made lower the raw materials you need, and when a recipe takes any plank or any leaves, all of them count.

Turn on **Add what the machines need** and the list also asks for the materials of the machines you do not have yet, counted once.

### Power the line

![The power options](docs/power.png)

Click the SU figure to see what can move the line: how many water wheels, large water wheels, windmills with their sails, or steam engines with their boiler.

### Build an engine

![The four types of engine, built](docs/engine.png)

Need more stress and not a line? Press **Build an engine**, write the SU it must hold and pick its speed and what drives it:

- **Water wheels:** no fuel, just water.
- **Windmill:** no fuel either, but it needs the most room.
- **Steam:** the most SU in the least ground. A barrel holds the coal, and its own water wheels move the pump and the arm that feeds the burners.
- **Portable engines:** small, and they burn any furnace fuel. Mechanical arms feed them from a barrel. You need Create Aeronautics for this one.

It comes out like a line: as a ghost factory, as a schematic, saved in the tube or as a code, with its list of blocks and, if you want, a building of its own. The drawer says how much coal it burns in an hour, how long full barrels last and what to do to start it. If the shaft turns against yours, tick **Turn the other way**.

![The four types side by side](docs/compare.png)

**Compare types** shows the four side by side for the SU you asked: size, blocks, coal per hour and materials. Click one to use it.

**Expand an engine you have.** Mark it with the tube (sneak and right-click a part that turns) and press **Expand its engine**. Write how much it must hold in total and Linewright builds only what is missing. Check that both turn the same way before you join them.

### See where each machine goes

![A ghost factory](docs/ghost.png)

The cube button shows the machines of the line in the world, see-through, each one in its place. Right-click to fix them there. Each ghost goes away when you place the right block, and it is still there the next time you join. It is the same factory as the schematic, block by block.

Before you fix it, the corner says how many blocks are in the way, in red, and how many have no ground under them. Sneak and right-click, and the ghost arranges itself in the free space there is.

### Build it layer by layer

![The layer guide](docs/guide.png)

A ghost factory shows one layer at a time, from the ground up. With the tube in your hand, the corner says which blocks that layer still needs. Liquids come last. A red outline marks a block that is wrong or turned, a yellow one marks a block without its filter or its numbers; look at it to read how to fix it. The switch **Build it layer by layer**, in the space of the line, brings back the whole ghost at once.

Some blocks of a layer have nothing under them yet, so bring something to stand on and to place them against.

### Build it with friends

Place the ghost factory, press **Build as a team** on the drawing board and share it. Everyone who joins sees the same ghost, each layer is split among them, and what is not yours takes the color of the player who builds it.

### Find what slows a factory down

![A marked factory](docs/factory.png)

Sneak and right-click any spinning part of a factory with the tube to mark it (up to 8). With the tube in your hand, every machine gets an outline: green when it works, yellow when it waits, red when it stopped, thick orange when it is the slowest one. The corner says which one holds the rest back, and compares it with your saved lines.

While you carry the tube, Linewright also tells you in chat when a machine stops and why, for example "Mechanical Press 3 stopped: no Iron Ingot arrives". It gives one message per stop, and only for the factories you marked. You can turn it off in the mod settings.

It knows Create's presses, mixers, millstones, crushing wheels, saws, deployers, spouts and mechanical crafters. It does not watch fans or machines from other mods.

### Control Board

Craft a **Control Board** (andesite alloy in the corners, glass panes on the sides, redstone in the center), put it on a wall and right-click it with a tube that has marked factories. It shows live what each factory makes per minute, how many machines work and which one stopped. Boards side by side join into a larger screen.

### Read a factory you already have

![Reading a marked factory](docs/read.png)

Mark a factory, let it run until the result comes out and press **Read a factory** on the drawing board. Linewright opens it as a line: what it makes, the recipe of each step and the most those machines can do in 10 minutes. Then you can change it, share it or build another one. It copies what the factory does, not where each block is.

What arrives from outside is left as a material. If a machine has not worked yet, it names it, because its step may be missing. Fans are read by what they blow through. It cannot read machines from other mods or steps done by hand.

### Make a line bigger

![Upgrading a line](docs/upgrade.png)

**Upgrade** says which machines to add to get more out of a line you already built. Machines are counted whole, so twice the output often takes less than twice the machines.

### Compare recipes

Click a card with several recipes and press **Compare recipes**: you see the materials, machines and SU of the whole line with each one, and the lowest of each in green. Click one to use it.

### Plan the whole base

![Several lines together](docs/base.png)

With two or more lines in the tube, **Whole base** adds them up: materials, machines and power. Pick which lines count. What you already have is counted only once. **Build them together** turns them into a single factory.

### Several products in one factory

A line can make up to 8 products. Parts they have in common are made once, everything shares one storage and one engine, and each product comes out in its own barrel.

### Make the raw materials too

**Make raw materials** adds a cobblestone generator, iron from washed gravel and a tree farm that cuts and replants itself, so there is less to gather by hand.

### Fit it in your base

![The size of a line and its layout from above](docs/space.png)

The last button on the left opens the space of the line. Write the most it can take, in blocks: width, length and height. Leave a box empty for no limit. The machines are laid out as close as they can go with room to walk, on a second floor if they need it, and the map shows where each step goes. If they do not fit, it tells you how much room they need. The size counts machines and shafts, and also the belts, pipes and power source you turn on; leave extra room for whatever you add yourself. Save the line to keep its size.

### Floor, walls and roof

![Lines inside their buildings](docs/building.png)

In the space of the line, **Floor and walls** puts the line in a building of stone, wood, brick, industrial iron or deepslate. Choose the floor only, the floor with walls, or a roof too. The walls have windows and a door in front, there is light in the floor and the roof, and a gap where a shaft has to come in. The drawer says how many blocks it takes. The line sits one block higher, on its floor, and the largest size counts the building.

### Plug and play

A new line starts already joined and compact (**Mini**, in the space of the line): one machine for each step, and each one hands its work straight to the next. There is little to do by hand:

1. Fill the barrels. Each one has a sign with what goes in it. In a line with side branches some barrels are higher up, beside the machine that uses them, and the same material can go in several: the sign says how much goes in each one.
2. Pour water or lava where the signs say. An open trapdoor marks each spot: click through it with the bucket.
3. Turn the shaft, or choose a power source and let the factory turn itself.
4. Take the result from its barrel. That one has a sign too.

![A compact line](docs/mini.png)

- About one line in thirteen still works around an item vault, with its barrels in a row at the front: most sequenced assemblies, mixtures with a liquid and lines with a step by hand. Those always keep a few pieces inside, so put in some extra of each material, more if the line has many steps.
- Mechanical arms hand out the ingredients of crafting recipes, big mixtures and sequenced assembly, so a precision mechanism comes out with nothing by hand.
- What only another kind of machine can make, such as AE2's inscriber or a cooking pot, is asked for ready-made in the barrels with the other materials, and so are the liquids another step would make. Click its card and pick the recipe if you want its steps drawn.
- A few steps are still by hand, such as smithing or mechanical crafting larger than 3 × 3 when they make the item you asked for. Their machines go on one side with barrels, and the drawer tells you.
- Lines with a vault need brass funnels and threshold switches, which stop each material when the vault has enough of it. Placing any line by hand, look at each ghost to see its filter and its numbers; the Schematicannon sets them itself.
- A factory keeps working while the barrel of the result has room: items that do not stack fill it with 27.
- Set the largest height to get fewer floors on more ground.

### With belts

Choose **With belts** in the space of the line when speed matters more than room: it uses all the machines the line needs. When one compact line already makes what you asked for, it stays that way. When it does not, you get several side by side on one shaft, or a longer line where each material has its own belt and one that is left over never blocks another.

![A line with its belts](docs/belts.png)

- It needs more ground. The map shows it before you build, and the size you set still counts. It takes a while to start: the belts fill up first.
- What a step makes besides its product goes to a barrel of its own. Empty it now and then: if it fills up, that step stops.
- A liquid you bring goes in the tank at the end of its pipe. A liquid made by a step goes by pipe to the next one when it is close enough.
- If long belts would leave steps by hand that the compact layout can join, the line changes to compact by itself and tells you.

### A factory that runs by itself

![A compact line with its water wheels](docs/wheels.png)

Two more choices in the space of the line:

- **Power source.** Click it to put an engine in front of the line, already joined and geared to the speed you chose. Each click changes the type: water wheels, windmill, steam or portable engines. The drawer says how to start it and how much coal it burns. If the line needs too much, it says so and you connect your own source.
- **Keep in the barrel.** Write an amount, up to 1,536 of an item that stacks to 64. The line stops when the barrel of the result has it and starts again when a quarter is gone. It uses a clutch and a pair of redstone links. For a second factory of the same item nearby, save the schematic again and use the new file: each file has its own signal. If you build both by hand, change the frequency of the links in one.

### Build it with the Schematicannon

![A line placed by the Schematicannon](docs/schematic.png)

The sheet button under the cube saves the line as a Create schematic. Load it at a Schematic Table and let the Schematicannon place the machines, already joined by shafts: connect your power source to the loose shaft of each group (the purple motors in the picture), unless the line brings its own. Lava, water and the arrows of the mechanical crafters are up to you.

### Open a line from JEI

![The button next to a JEI recipe](docs/jei.png)

With JEI, every recipe has a button that opens the line of its item. The **L** key does the same for the item under the cursor, and you can change it in the controls.

### Share a line

The copy button turns the line into a short text code. Send it to a friend; they press Ctrl+V on their drawing board and get the same line, even on another server. If a recipe is different there, Linewright says so.

Linewright reads the recipes loaded in your game, so it also plans with the ones added by other mods and datapacks. The "how to get it" notes cover vanilla, Create and some addons.

If another mod has a recipe Linewright cannot read, the board says so at the bottom, and the panel of that item tells you a way to make it is missing.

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

**Lo que falta:** el botón de faltantes compara la línea con lo que traes. Para contar también un cofre, barril, bóveda o tanque, agáchate y haz clic derecho en él con el portaplanos (caben 32). Si activas **Sumar lo que piden las máquinas**, la lista pide también los materiales de las máquinas que aún no tienes.

**Energía:** haz clic en los SU para ver cuántas ruedas hidráulicas, molinos o motores de vapor mueven la línea.

**Hacer un motor:** si lo que te falta es estrés y no una línea, oprime **Hacer un motor**, escribe los SU que tiene que aguantar y elige la velocidad y el tipo: ruedas hidráulicas, molino, vapor o motores portátiles (estos piden Create Aeronautics). Sale como una línea: en fábrica fantasma, en esquema, guardado o en código, con sus materiales y hasta con edificio. Te dice cuánto carbón quema por hora, cuánto duran los barriles llenos y cómo arrancarlo. Si gira al revés que tu eje, prende **Que gire al otro lado**. **Comparar tipos** los pone lado a lado con su tamaño, sus bloques, su carbón y sus materiales.

**Ampliar un motor:** marca el que ya tienes con el portaplanos, oprime **Ampliar su motor** y escribe cuánto debe aguantar en total. Linewright arma solo lo que falta. Antes de unirlos revisa que los dos giren al mismo lado.

**Fábrica fantasma:** el botón del cubo muestra las máquinas en el mundo, transparentes, cada una en su lugar. Clic derecho para fijarlas. Cada una desaparece cuando pones el bloque correcto. Es la misma fábrica que la del esquema, bloque por bloque. Antes de fijarla, la esquina dice cuántos bloques estorban, en rojo, y cuántos no tienen piso abajo. Agáchate y haz clic derecho, y se acomoda sola en el espacio libre que hay.

**Construir en equipo:** pon la fábrica fantasma, oprime **Construir en equipo** en la mesa de dibujo y compártela. Todos los que se unan ven la misma, cada capa se reparte y lo que no te toca se ve del color de quien lo construye.

**Tablero de control:** se fabrica con aleación de andesita en las esquinas, paneles de cristal a los lados y redstone en el centro. Ponlo en una pared y hazle clic derecho con un portaplanos que tenga fábricas marcadas. Enseña en vivo lo que hace cada una por minuto, cuántas máquinas trabajan y cuál se paró. Varios juntos forman una pantalla más grande.

**Qué frena tu fábrica:** agáchate y haz clic derecho en cualquier pieza que gire con el portaplanos para marcar su fábrica (caben 8). Con el portaplanos en la mano verás en verde la máquina que trabaja, en amarillo la que espera, en rojo la parada y con contorno grueso naranja la más lenta. Mientras lo traigas contigo, te avisa en el chat cuando una máquina se para y por qué. Se puede apagar en la configuración del mod. No vigila ventiladores ni máquinas de otros mods.

**Construir por capas:** la fábrica fantasma enseña una capa a la vez, de abajo hacia arriba. Con el portaplanos en la mano, la esquina dice qué bloques faltan en ella. Los líquidos van al final. En rojo sale el bloque equivocado o mal girado, y en amarillo el que no tiene su filtro o sus números; míralo para saber qué hacer. Si prefieres verla completa, apaga **Construir por capas** en el espacio de la línea. Algunos bloques no tienen nada abajo todavía, así que lleva con qué apoyarlos.

**Leer una fábrica que ya tienes:** márcala, déjala trabajar hasta que salga el resultado y oprime **Leer una fábrica** en la mesa de dibujo. Se abre como línea: qué produce, con qué receta cada paso y lo más que alcanzan a hacer esas máquinas en 10 minutos. Después la puedes cambiar, compartir o volver a construir. Copia lo que hace la fábrica, no dónde está cada bloque. Lo que llega de fuera queda como material, y si una máquina no ha trabajado te dice cuál. No lee máquinas de otros mods ni pasos hechos a mano.

**Piso, paredes y techo:** en el espacio de la línea, **Piso y paredes** la mete en un edificio de piedra, madera, ladrillo, industrial o pizarra profunda. Puede ser solo el piso, con paredes o también con techo. Lleva ventanas, luz y una puerta al frente, y deja un hueco donde entra un eje. Te dice cuántos bloques pide, y el tamaño máximo ya lo cuenta.

**Ampliar una línea:** te dice qué máquinas agregar para sacar más de una línea que ya construiste. Muchas veces el doble de producción pide menos del doble de máquinas.

**Comparar recetas:** haz clic en una ficha con varias recetas y verás los materiales, las máquinas y los SU de toda la línea con cada una. En verde sale lo más bajo.

**Toda la base:** con dos o más líneas en el portaplanos, suma los materiales, las máquinas y la energía de las que elijas. Lo que ya tienes se cuenta una sola vez. **Armarlas juntas** las convierte en una sola fábrica.

**Varios productos en la misma fábrica:** una línea puede hacer hasta 8. Las piezas en común se hacen una sola vez, con un solo almacén y un solo motor, y cada producto sale en su barril.

**Hacer materia prima:** agrega un generador de piedra, hierro de grava lavada y una granja de árboles que tala y replanta sola, para juntar menos cosas a mano.

**Conectar y listo:** una línea nueva ya empieza unida y compacta (**Mini**, en el espacio de la línea), con una sola máquina por paso, y cada una le pasa lo suyo a la siguiente. Llena los barriles: cada uno tiene un cartel con lo que lleva. Si la línea tiene ramas, algunos quedan más arriba, junto a la máquina que los usa, y el mismo material puede ir en varios: el cartel dice cuánto va en cada uno. Echa agua o lava donde dicen los carteles, gira el eje o elige una fuente de giro, y saca el resultado de su barril. Una de cada trece todavía trabaja alrededor de una bóveda, con sus barriles en fila al frente; esas guardan unas piezas adentro: mete un poco de más de cada material. Unos brazos mecánicos reparten los ingredientes, así que un mecanismo de precisión sale sin nada a mano. Lo que solo hace otro tipo de máquina, como el inscriptor de AE2 o la olla, y los líquidos que haría otro paso, se piden ya hechos; haz clic en su ficha y elige la receta si quieres ver sus pasos. Quedan a mano unos pocos pasos, como la mesa de herrería o los ensambles de más de 3 × 3 cuando hacen el objeto que pediste: van a un lado con sus barriles y la pantalla te avisa. Las de bóveda piden embudos de latón e interruptores de umbral, que detienen cada material cuando ya hay bastante en la bóveda. Si pones un alto máximo, usa menos pisos y más terreno.

**Una fábrica que trabaja sola:** en el espacio de la línea hay dos opciones más. **Fuente de giro** pone un motor al frente, ya unido y con los engranes para llegar a la velocidad que elegiste. Cada clic cambia el tipo: ruedas hidráulicas, molino, vapor o motores portátiles. Te dice cómo arrancarlo y cuánto carbón quema. **Mantener en el barril** para la línea cuando el barril del resultado junta la cantidad que escribas y la arranca otra vez cuando falta una cuarta parte. Usa un embrague y un par de enlaces de redstone. Para poner cerca otra fábrica de lo mismo, guarda el esquema otra vez y usa el archivo nuevo: cada archivo trae su propia señal. Si armas las dos a mano, cambia la frecuencia de los enlaces de una.

**Construir con el esquematicañón:** el botón de la hoja, abajo del cubo, guarda la línea como esquema de Create. Cárgalo en una tabla de esquemas y el esquematicañón pone las máquinas, ya unidas con ejes. Conecta tu fuente de giro al eje suelto de cada grupo, si la línea no trae la suya. La lava, el agua y las flechas de los ensambladores van por tu cuenta.

**Que quepa en tu base:** el último botón de la izquierda abre el espacio de la línea. Escribe lo más que puede ocupar, en bloques: ancho, largo y alto. Lo que dejes vacío no tiene límite. Las máquinas quedan lo más juntas que se pueda, con lugar para pasar, y si hace falta en un segundo piso; el mapa enseña dónde va cada paso. Si no caben, te dice cuánto lugar necesitan. Cuenta máquinas y ejes, y también las bandas, los tubos y la fuente de giro que prendas: deja lugar aparte para lo que pongas tú. Guarda la línea para conservar el tamaño.

**Con bandas:** elígelo en el espacio de la línea cuando importa más la velocidad que el lugar. Usa todas las máquinas que hacen falta: si con una compacta alcanza, se queda así; si no, pone varias juntas en un mismo eje, o una más larga donde cada material va en su propia banda. Ocupa bastante más y tarda en arrancar porque primero se llenan las bandas. Vacía de vez en cuando los barriles de lo que sale de más: si se llenan, ese paso se detiene. Si con bandas largas quedaran pasos a mano que en compacto sí se unen, la línea se cambia sola a compacta y te avisa.

**Recetas que no entiende:** si otro mod trae una receta que Linewright no sabe leer, la mesa te avisa abajo y el panel de ese objeto te dice que falta una forma de hacerlo.

**Desde JEI:** cada receta tiene un botón que abre la línea de su objeto. La tecla L hace lo mismo con el objeto bajo el ratón.

**Compartir:** el botón de copiar convierte la línea en un código de texto. Tu amigo lo pega con Ctrl+V en su mesa y abre la misma línea, aunque juegue en otro servidor.

Va en el cliente y en el servidor. JEI es opcional.
